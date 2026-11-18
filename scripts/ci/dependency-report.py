"""Compare OSV findings for the candidate and PR base, and record package coordinates."""
import json
import re
import sys
from pathlib import Path


def coordinate(value):
    if not re.fullmatch(r"[A-Za-z0-9_@./:+$~^(-][A-Za-z0-9_@./:+$~^()-]{0,249}", value):
        raise ValueError("Unexpected OSV package or advisory coordinate")
    return value


def read_scan(path):
    findings = set()
    packages = set()
    sources = set()
    unresolved = set()
    payload = json.loads(path.read_text(encoding="utf-8"))
    for result in payload["results"]:
        if result["packages"]:
            sources.add(result["source"]["path"])
        for item in result["packages"]:
            package = item["package"]
            ecosystem, name = (coordinate(package[key]) for key in ("ecosystem", "name"))
            if not package.get("version"):
                unresolved.add((ecosystem, name))
                continue
            identity = (ecosystem, name, coordinate(package["version"]))
            packages.add(identity)
            findings.update((*identity, coordinate(vulnerability["id"]))
                            for vulnerability in item.get("vulnerabilities", []))
    if unresolved.difference((ecosystem, name) for ecosystem, name, _ in packages):
        raise ValueError("Dependency resolution did not supply all package versions")
    if len(sources) != 3 or {item[0] for item in packages} != {"Maven", "npm"}:
        raise ValueError("Scan did not cover Maven and both npm lockfiles")
    return findings, packages


current, inventory = read_scan(Path(sys.argv[1]))
base = Path(sys.argv[2])
existing = read_scan(base)[0] if base.is_file() else set()
added = current - existing
remaining = current & existing

Path(sys.argv[3]).write_text(
    "ecosystem\tpackage\tversion\n" + "".join("\t".join(row) + "\n" for row in sorted(inventory)),
    encoding="utf-8",
)

print("## Dependency advisories")
print(f"\n{len(inventory)} package versions scanned across Maven and both npm lockfiles.\n")
for title, findings in (("New in PR" if base.is_file() else "Findings on main", added),
                        ("Also present in PR base", remaining)):
    print(f"### {title} ({len(findings)})\n")
    for ecosystem, name, version, advisory in sorted(findings):
        print(f"- `{ecosystem}:{name}@{version}` — [{advisory}](https://osv.dev/{advisory})")
    print()

sys.exit(bool(added))
