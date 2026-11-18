"""Publish JUnit counts and test identifiers. Omit all output, attributes with paths, and messages."""
import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path


def identifier(value):
    return value if re.fullmatch(r"[A-Za-z0-9_.$-]{1,250}", value or "") else "redacted"


output = Path(sys.argv[1])
output.mkdir(parents=True, exist_ok=True)
counts = Counter()
failures = []
for index, report in enumerate(sorted(sys.argv[2:]), 1):
    if not Path(report).is_file():
        continue
    sanitized = ET.Element("testsuites")
    for suite in ET.parse(report).iter("testsuite"):
        clean_suite = ET.SubElement(sanitized, "testsuite", name=identifier(suite.get("name")))
        suite_counts = Counter()
        for test in suite.findall("testcase"):
            classname = identifier(test.get("classname"))
            name = identifier(test.get("name"))
            status = next((tag for tag in ("error", "failure", "skipped") if test.find(tag) is not None), "passed")
            clean_test = ET.SubElement(clean_suite, "testcase", classname=classname, name=name)
            if status != "passed":
                ET.SubElement(clean_test, status)
            if status != "passed":
                failures.append(f"- {status}: `{classname}.{name}`")
            suite_counts[status] += 1
        clean_suite.attrib.update(tests=str(sum(suite_counts.values())), failures=str(suite_counts["failure"]),
                                  errors=str(suite_counts["error"]), skipped=str(suite_counts["skipped"]))
        counts.update(suite_counts)
    ET.ElementTree(sanitized).write(output / f"TEST-{index}.xml", encoding="utf-8", xml_declaration=True)

details = "\n".join(failures[:50])
summary = ("No JUnit test cases reported.\n" if not counts else
           f"**{sum(counts.values())} tests** · {counts['passed']} passed · {counts['failure']} failures · "
           f"{counts['error']} errors · {counts['skipped']} skipped\n\n{details}\n")
(output / "summary.md").write_text(summary, encoding="utf-8")
