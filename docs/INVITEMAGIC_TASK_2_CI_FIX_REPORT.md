# Task 2 CI fix report

## Root cause

The pushed `feat/multi-event-invitations` commit `2cf06a7` changed the declaration of `ShapedCardText.outline(...)` to `outliclearne(...)`. The existing Hindi card renderer still called `outline(...)` at `SvgTemplateRenderer.java:67`. A clean archive of that commit reproduced the failure using the Maven command from the Actions job. The GitHub merge ref for PR #12, `d33cad2`, had the identical Git tree `02f2789c7ed53824f3d8a8c00a2c5a242c5dcf30` and the same misspelled declaration.

```text
maven-compiler-plugin:3.15.0:compile (default-compile)
SvgTemplateRenderer.java:[67,34] cannot find symbol
  symbol:   method outline(java.lang.String,double,double,float,java.lang.String,int)
  location: class com.invitemagic.rendering.ShapedCardText
```

The failing step runs Maven's `test-compile` lifecycle and then the classpath plugin. Maven stopped during **main source compilation**, before test compilation or classpath generation. The failure reproduced on Windows with the committed Bash wrapper, so it is independent of Linux filesystem case and classpath separators. Maven emitted repository-metadata warnings during the online invocation. After the source correction, the same invocation compiled and wrote the classpath successfully.

GitHub CLI was unavailable locally. An unauthenticated request to the Actions API returned HTTP 404. The underlying failure was captured from the matching Git source tree, and the hosted job's raw log remains unavailable.

## Changes

| File | Change |
| --- | --- |
| `src/main/java/com/invitemagic/rendering/ShapedCardText.java` | Restored the original `outline` method name. The signature, caller and rendering body are the same as before Task 2. |
| `docs/INVITEMAGIC_TASK_2_CI_FIX_REPORT.md` | Recorded the reproduction and verification. |

The workflows, Maven POM, wrapper and its SHA-256 pin, test inputs, authorization and all Flyway migrations V001–V005 remain unchanged. The full Maven suite ran with its existing test configuration.

## Environment and Git audit

- Inspected all three Actions workflows, `scripts/ci/backend.sh`, `pom.xml`, `.gitattributes`, both wrapper entry points and `.mvn/wrapper/maven-wrapper.properties`. The backend workflow uses Ubuntu 24.04 and Temurin 25. The local reproduction used Windows, Git Bash, Temurin 25.0.4.1 and the pinned Maven 3.10.0 wrapper distribution. The POM uses the Spring Boot 4.1.2 parent and Java release 25. The rebuilt class has Java 25 bytecode (major version 69).
- The Bash scripts are tracked with LF and explicitly invoked through Bash. `bash -n` accepted the wrapper and backend script. The Ubuntu script joins classpath entries with colons. Windows Java uses semicolons. Neither classpath is read until Maven successfully compiles.
- Audited 133 production Java files, 33 test Java files and 24 main resource files with Git. The audit found no untracked or ignored inputs in those trees, path collisions under case folding, or Java package/type filename case mismatches. Exact tracked paths include the Devanagari font, template SVG, locale bundles, Spring frontend bundle and V005 migration.
- The backend script captures the Maven output in its disposable workspace. On failure it prints a summary line and then removes the workspace at exit. This explains the limited diagnostic text reported from Actions.

## Verification

| Check | Result |
| --- | --- |
| CI Maven command on the pushed source tree | Reproduced the missing-method error with exit 1 in main compilation. |
| Same Bash wrapper command with the one-line fix | Passed. Compiled 133 production and 33 test Java sources and wrote the dependency classpath. |
| JDK and wrapper checks | Passed. Java 25 bytecode, wrapper distribution version and shell syntax verified. |
| Full Maven regression on guarded native MySQL 8.4.11 | Build and packaging passed. 138 tests discovered, 136 passed, 2 skipped, 0 failures or errors. Hindi rendering, invitation messaging, ceremony concurrency, fresh and V004-upgrade migrations, and restore passed. |
| Frontend lint, Vitest and TypeScript/Vite build | Passed. 36 Vitest tests across four files. |
| Git whitespace and migration checks | Passed. Git found no changes to V001–V005. |

Local evidence is under `target/task2-ci-repro-*/maven.log`, `target/task2-ci-repro-*/maven-fixed.log` and `target/task2-ci-verify.log`. The reproduction command was run from a clean source archive with the classpath written outside the archive:

```bash
bash ./mvnw -B -ntp -DskipTests test-compile dependency:build-classpath "-Dmdep.outputFile=$work/classpath"
```

For the full test run, a separate clean workspace and `BootstrapTestDatabase` supplied an isolated loopback MySQL fixture. The test command was:

```powershell
.\mvnw.cmd -o -B -ntp '-Dspring.datasource.password=' -DfailIfNoTests=true verify
```

The two existing symlink tests, `ReliableGenerationTests.symlinkedOutputCannotBePublished` and `LocalAssetStoreTests.symlinkEscapeIsRejected`, skipped because Windows disallows unprivileged symlinks on this runner.

Linux container smoke and a new hosted Actions run were not executed here. Docker and a local Linux environment were unavailable. Changes are unstaged on `feat/multi-event-invitations`. No commit or push was made.
