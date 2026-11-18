# Remediation 06 — CI/CD and deployment readiness

## Baseline and repository inspection

Inspection on 18 November 2026 started from a clean `chore/ci-cd-deployment-readiness` worktree at `586808b5faa7dce44e1fe88d8a68aca247928bf4`. That commit matched local `main` and the recorded `origin/main` and was the merge base. PR #4 merged Task 5 commit `d1dd7c1`; Task 4 was already integrated. The intended PR base is `main`. No branch switch, fetch/pull, staging, commit, push, PR or repository settings change was performed. [Task 4 storage report](REMEDIATION_04_STORAGE_RECOVERY.md) · [Task 5 Flyway report](REMEDIATION_05_FLYWAY_REPORT.md)

The Java root uses Spring Boot 4.1.2, Java 25, Maven wrapper 3.10.0 and Surefire. There is no configured Failsafe suite. The frontend is `frontend/`, with an npm lockfile, React 19, Vite, TypeScript, ESLint, Vitest and a separate Playwright runner. The root npm lockfile is for TypeScript tooling. No workflow or Dockerfile existed. Actuator was already present with an application security chain that denied unlisted routes. The two existing application configuration files were the shared defaults and the strict `storage-production` profile. The existing managed and legacy roots, stable keys, SHA-256 checks, `.stage` and `.ready` lifecycle and restore behavior informed the health and mount design. No persistent database or asset root was inspected. The Task 5 report's comparison of the development database to V002 is historical evidence with no approval to adopt or migrate.

## Workflows

All three workflows target PRs into `main` and pushes to `main`. Jobs use `ubuntu-24.04`, bounded timeouts and `contents: read`, with checkout credentials discarded. No deployment triggers, publishing scopes or repository secrets are required.

| Job | Gates |
| --- | --- |
| Java, MySQL, Flyway and container smoke | Temurin 25, wrapper verifies Maven distribution checksum, Maven dependency cache, guarded fixture bootstrap, complete `verify`, both Docker builds, private HTTP smoke and readiness failures. PRs read the Maven cache without saving it. |
| React lint, tests, typecheck and build | Node 24.19.0, npm download cache keyed to the frontend lockfile, `npm ci`, ESLint, headless Vitest and `npm run build` (TypeScript and Vite). |
| Maven and npm advisory review | Pinned OSV-Scanner and SHA-256 verification, Maven dependency resolution and both npm lockfiles, advisory comparison to the PR base and a coordinate-only package inventory. |

Backend and frontend publish a job summary and sanitized JUnit XML for seven days on success and failure. Test output, stack traces, properties, paths and messages are omitted. Maven/fixture/container build output is confined to the runner's temporary workspace. The reporting step looks for either Surefire or Failsafe XML. Bundles, source maps, fixtures, raw test logs and database files are excluded from uploads. The frontend Vite config disables production source maps.

## Disposable MySQL and storage

Task 3 and 4 tests require a shared MySQL service, real transactions and generation/storage fixtures. Task 5 and the restore test also create additional schemas. A dedicated Docker container on a new private bridge network supports both with one MySQL 8.4.11 instance per verification job. The script selects a random published loopback port and mounts a new 1 GiB tmpfs at a random `/invitemagic-ci-<32 hex>` datadir. Its root account and signing keys are test fixtures. The Java guard requires a loopback JDBC URL, a non-default port, a permitted fixture catalog and MySQL 8.4 with the exact provisioned `@@datadir`. Native runs require the real server path under the workspace's ignored `target/`. The previous marker-based native mode still checks the real path and loopback port 13307.

The host guard checks server identity before creating a schema. Fresh bootstrap subsequently verifies each target and migrates V001 (canonical pre-storage schema through historical V011) and V002 (immutable storage, historical V012 equivalent), validates checksums, proves repeated migration is a no-op and seeds a synthetic template. Tests retain separate generated schemas for migration, explicit baseline 1 plus V002, baseline 2 plus no-op, startup and restore. The app normally uses Hibernate `validate` and Flyway disabled. Bootstrap has no implicit baseline or clean operation. The original manual migration files remain outside the active Flyway location.

JUnit and Spring integration roots live under the runner-created JVM temp directory. The initializer rejects absolute roots outside that directory. Managed retention and backfill tests explicitly enable apply inside their fixture. Other contexts and the container smoke leave apply off. The storage fencing test now pauses filesystem deletion after its transaction has committed and verifies the `DELETING` state before testing publication. The script removes the containers, test network, image tags and temp storage on exit.

## Packaging and runtime

The backend image copies the jar produced by `verify`. The Maven build is outside Docker so image packaging reuses the tested artifact. Local verified jar SHA-256: `81ffcc7ccb5c116b4d0deee94f125f32fc073ee27cd2f805da4ebce910bcca19`. Archive listing confirmed the deployment configuration and migration resources were present and had no local settings or uploaded assets. CI uses the commit timestamp for archive output. Both image recipes and the MySQL runner use Docker Registry-verified digests. The backend runs as UID/GID `10001:10001` on Temurin 25 JRE and uses the existing `storage-production` profile. The frontend uses Node 24.19.0 in its build stage and Nginx UID/GID `101:101` at runtime. Same-origin `/api/` uses the private `backend:8080` network alias. Nginx serves SPA route refreshes and blocks management paths. It disables access logs that could contain share or guest tokens. Docker build contexts use allowlists.

The profile requires explicit runtime JDBC, JWT and managed/legacy mount configuration. Legacy roots are checked for readability and symbolic links in strict mode. The runtime listens on port 8080 and binds the status-only management probes to loopback port 8081. Liveness reports application state. Readiness also checks the DB and storage root accessibility and capacity. File checks are read-only. The generation minimum usable-space limit acts as the readiness threshold. The deployment runbook covers graceful shutdown, private external mounts, separately approved migration/adoption, coordinated restore and the single-node limit. [Deployment and recovery runbook](INVITEMAGIC_DEPLOYMENT_RUNBOOK.md)

## Actual verification

Local baseline was Temurin 25.0.4.1, Maven wrapper 3.10.0, MySQL 8.4.11, Node 24.19.0 and npm 11.17.0 on Windows. Local DB tests used an initialized test-only server on `127.0.0.1:13308` with a new `target/task6-mysql-<random>` datadir. Spring/JUnit storage used new `target/task6-temp*` roots; no live storage or data was mounted.

| Verification | Result and evidence |
| --- | --- |
| Java 25 compile and full backend `mvnw.cmd -B -ntp -DfailIfNoTests=true verify` | **PASS** · 116 total, 114 passed, 0 failures/errors and 2 Windows symlink privilege cases marked **SKIPPED**: `ReliableGenerationTests.symlinkedOutputCannotBePublished` and `LocalAssetStoreTests.symlinkEscapeIsRejected`. `target/task6-backend-verified.log` records BUILD SUCCESS and the repackaged jar. The earlier retention assertion failed before the test synchronization fix. Linux execution of both skipped cases is pending. |
| Flyway/bootstrap, fresh install, no-op, validation and adoption | **PASS** · Bootstrap applied V001/V002 then validated and executed zero on repeat. `FlywayMigrationTests` (4) and `FlywayStartupTests` (1) covered constraints, structure/drift, guarded legacy baseline 1 and baseline 2, duplicate/missing/changed scripts, partial MySQL DDL and migrate-before-Hibernate. See `target/task6-bootstrap.log` and `target/task6-backend-verified.log`. |
| Storage restore and authorization | **PASS** · Restore case moved the original fixture root offline, copied schema history, and verified managed/legacy bytes, ownership, public generic/guest shares and revoked/expired denials. See `RESTORE_DRILL_PASS` in Maven output. |
| Development DB or live roots | **NOT RUN** · No connections or writes to persistent environments, no persistent schema changes, cleanup or backfill. |
| `npm ci --no-audit --no-fund`, `npm run lint`, Vitest and `npm run build` | **PASS** · 232 installed packages, lint passed, 27 tests passed, 0 failed or skipped. TypeScript and Vite build passed. Local JUnit report `target/task6-vitest.xml`. |
| Packaged backend on Windows with a disposable server | **PASS** · The jar rejected missing and relative storage roots and a verified empty schema. A high free-space threshold gave readiness 503 with liveness 200. A healthy run returned status-only readiness 200, denied management on the app port, denied an unauthenticated private request and served the synthetic catalog and preview. Wrong datadir bootstrap was rejected. After guarded MySQL shutdown the app returned readiness 503 and liveness 200. See `target/task6-native-smoke.log`. |
| Playwright real-backend browser test | **PASS** · `npm run test:e2e` ran 1 Chromium test with 0 failures/skips against a separately bootstrapped MySQL schema and the verified jar. The temporary frontend workspace exercised registration, sign-in, creation/edit, private downloads, ownership checks, guest and generic sharing, revocation and RSVP. See `target/task6-browser-smoke.log`. |
| Workflow and Dockerfile static validation | **PASS** · actionlint 1.7.12, Bash syntax for the three scripts, hadolint 2.15.1 for both images and `git diff --check`. Registry manifest lookups returned all three pinned image digests. |
| Sanitized results and advisory comparison | **PASS** · Validated both JUnit sanitizers and OSV comparison/inventory locally. Security detail below. |
| Docker build, Nginx proxy smoke, Linux permission fault and image shutdown | **NOT RUN** · Docker and WSL are unavailable on this Windows host. The hosted job contains these gates. The separate Playwright config for Spring Boot hosting the compiled React bundle was outside this Docker verification and was also **NOT RUN**. |
| GitHub-hosted runner | **NOT RUN: requires GitHub Actions** · The worktree remains local. There are no new Actions run URLs or hosted results. |
| Production deployment or restore | **NOT RUN** · Requires separate approval, identified target, consistent backups with a restore drill, and hosted verification. |

## Dependency and workflow security

The checksum-pinned OSV scan covered **454 distinct package versions** in the candidate and compared to clean `main`. It found **zero newly affected pairs** and one inherited finding. `picomatch@4.0.7` is pulled in by Vite/Vitest tooling. The advisory is high severity and listed no patched version when reviewed. The frontend runtime image serves static output without Node or build dependencies. The PR comparison passes and the policy on `main` fails on outstanding findings. Resolve the finding or obtain explicit, time-bound risk review before release. No dependency versions were changed. [GitHub reviewed advisory](https://github.com/advisories/GHSA-fc5q-39xc-vjpf)

Monthly Dependabot checks Maven, npm and GitHub Actions with a two-PR limit per entry. Checkout, setup-java, setup-node and upload-artifact are official MIT-licensed GitHub actions pinned to verified release commits. OSV-Scanner is Apache-2.0 and requires no paid dependency-review feature. The generated TSV inventory lists coordinates. Image OS advisory scanning and repository-level secret scanning/push protection require separate review or settings. [OSV-Scanner](https://github.com/google/osv-scanner) · [GitHub Actions](https://github.com/actions)

## Files and human handoff

| Paths | Change |
| --- | --- |
| `.github/workflows/{backend-ci,frontend-ci,dependency-ci}.yml`, `.github/dependabot.yml` | Hosted checks, report retention and bounded update cadence |
| `scripts/ci/{backend,dependency-review}.sh`, `scripts/ci/{test-report,dependency-report}.py` | Disposable orchestration and sanitized summaries |
| `Dockerfile`, `.dockerignore`, `docker/healthcheck.sh`, `frontend/{Dockerfile,.dockerignore,nginx.conf}` | Non-root backend/frontend packaging, private probe and proxy |
| `.env.example`, `.gitignore`, `.gitattributes`, `.mvn/wrapper/maven-wrapper.properties` | Runtime example, env exclusion, Linux shell line endings and wrapper integrity |
| `SecurityConfiguration.java`, `LegacyAssetResolver.java`, `StorageReadiness.java`, `application-storage-production.properties` | Profile-scoped private probes, strict roots and release runtime configuration |
| `AuthTestInitializer.java`, `DisposableMysql.java`, `BootstrapTestDatabase.java`, `FlywayMigrationTests.java`, `FlywayStartupTests.java`, `ManagedStorageTests.java`, `StorageRestoreTests.java` | Shared isolation, fixture provisioning and deterministic test fencing |
| `docs/INVITEMAGIC_DEPLOYMENT_RUNBOOK.md`, this report | Operator guidance and evidence |

User-facing API routes, client code and migration SQL were preserved. Deployments using the strict profile must explicitly configure the datasource and private storage roots. The Nginx image needs the backend network alias. The new health listener is private. A maintainer must review and push the change, review the real runner checks including the dependency finding and Linux symlink cases, and approve any repository setting change. Adoption, production migration, traffic rollout and destructive maintenance are separate approvals.
