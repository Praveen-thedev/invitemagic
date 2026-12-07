# Flyway adoption and release runbook

Applies to Boot 4.1.2 / managed Flyway 12.4.0 / MySQL 8.4.11. See [baseline assessment](DB_SCHEMA_BASELINE_ASSESSMENT.md) and [Task 4 restore runbook](REMEDIATION_04_STORAGE_RECOVERY.md). Flyway stays **disabled** in shared application defaults. Hibernate stays `validate`; baseline-on-migrate is false; clean disabled; validation/naming enabled; out-of-order false; future/missing migration ignore patterns cleared.

## Required approval checkpoint

Before any persistent-environment write, the deployer/DBA must obtain explicit approval with a reviewed change ticket and a verified recoverable DB + asset checkpoint. Quiesce writes/cleanup as in Task 4, record versions and root mappings, and restore a copy to demonstrate recovery. Record server identity, port, catalog, account, expected tables/constraints, backups and exact migration artifacts/checksums. Neither a matching database name nor a successful Flyway connection proves it is the right server.

Use a separate migration identity with only required DDL/history/DML rights for its approved schema. Runtime credentials need ordinary application DML and schema/history read access as appropriate, not unrestricted server DDL. Prefer a deployer migration job with runtime Flyway disabled; if enabling startup migration after adoption, explicitly configure migration credentials via `SPRING_FLYWAY_USER`/`SPRING_FLYWAY_PASSWORD` from a secret store. Do not place passwords in command arguments, repository files or logs.

## Read-only identity and structural preflight

1. Confirm `SELECT DATABASE(), @@hostname, @@port, @@server_uuid, VERSION(), CURRENT_USER()` against the deployment inventory. Keep identity evidence restricted.
2. Export structure through `scripts/InspectDatabaseSchema.java`. This source launcher does SELECT/SHOW only, does not start Spring, and never calls Flyway. It reads credentials from environment/ignored local properties. Override its URL explicitly for each environment.
3. Build the expected V001 or V002 structure in a **separate empty disposable schema** with the same MySQL version/charset and export it. Use the returned structure, not an old environment's unreviewed dump.
4. Compare with `-Dschema.inventory.expected=<canonical structure export>`. Any difference aborts adoption. Review views, triggers, routines, events, grants, and data integrity separately.

Example read-only invocation after compiling/resolving runtime dependencies:

```powershell
.\mvnw.cmd -B -DskipTests compile dependency:build-classpath '-Dmdep.outputFile=target/migration-classpath.txt'
$schemaCp = 'target/classes;' + (Get-Content target/migration-classpath.txt -Raw).Trim()
java '-Dschema.inventory.url=jdbc:mysql://<reviewed-host>:<port>/<catalog>?serverTimezone=UTC' '-Dschema.inventory.expected=<reviewed-export>' --class-path $schemaCp scripts/InspectDatabaseSchema.java
```

The export contains schema definitions only. Do not commit environment dumps or credential material. The tool does not approve subsequent writes.

## Fresh installation — only a confirmed empty schema

Provision the schema explicitly with InnoDB support, `utf8mb4` and `utf8mb4_unicode_ci`. Supply the migration identity through a secret store/environment and use a reviewed Flyway **12.4.0** CLI installation/configuration. CLI provisioning is operational work, not an additional Maven plugin in this project.

Example reviewed configuration (substitute the exact target; commands below are instructions, NOT actions performed on development):

```text
FLYWAY_URL=jdbc:mysql://<approved-host>:<port>/<approved-catalog>?serverTimezone=UTC
FLYWAY_USER=<migration identity>
FLYWAY_PASSWORD=<secret-store injection>
FLYWAY_LOCATIONS=filesystem:src/main/resources/db/migration
FLYWAY_BASELINE_ON_MIGRATE=false
FLYWAY_CLEAN_DISABLED=true
FLYWAY_VALIDATE_ON_MIGRATE=true
FLYWAY_OUT_OF_ORDER=false
```

```powershell
flyway -ignoreMigrationPatterns= -validateMigrationNaming=true info
flyway -ignoreMigrationPatterns= -validateMigrationNaming=true migrate
flyway -ignoreMigrationPatterns= validate
```

Fresh migrations execute V001 through V007 without any baseline action. Review a separate reference-data step for active templates matching installed assets. No production template records are created by schema migration. Start the app with Flyway disabled and Hibernate validation, then perform authorized feature checks. A second migrate must be a no-op.

## Existing deployment — explicit adoption after approval

Do not execute these until backup/restore, identity and exact structural preflight have been signed off. The session's development snapshot matches Task 4, so its **proposed baseline is 2**. An independently verified pre-storage/V011 database uses **1**. Versions 001/1 and 002/2 are numerically equivalent; do not baseline using the old manual version 12.

```powershell
# Verified Task 4 structure ONLY; this records history without re-running existing SQL:
flyway -baselineVersion=2 -baselineDescription="Verified Task 4 adoption" baseline
flyway -ignoreMigrationPatterns= -validateMigrationNaming=true migrate
flyway -ignoreMigrationPatterns= validate
# Alternative ONLY for a verified V011 structure:
# flyway -baselineVersion=1 -baselineDescription="Verified V011 adoption" baseline
# flyway -ignoreMigrationPatterns= migrate  # applies V002 storage, V003 invitation language, V004 messages, V005 ceremonies, V006 video and V007 Studio drafts
```

Confirm `flyway_schema_history`: one successful BASELINE marker at the approved version, and successful SQL rows for migrations after it. Fresh databases have successful SQL rows for 001 through 007 with checksums. A database tracked at V003 applies V004 through V007. A database tracked at V004 applies V005 through V007. A database tracked at V005 applies V006 and V007. V003 gives existing invitation rows the English default while retaining their asset references. V004 creates an empty invitation message table and preserves invitation rows and asset references. V005 adds a default-zero schedule version to each wedding and creates an empty ceremony table. Before resuming writes on a V004 upgrade, confirm every existing wedding has schedule version zero, the ceremony table is empty, and representative invitations, messages and asset references match the checkpoint. `flyway info` and `validate` must agree. Recheck structure and record counts/relationships/asset references. Startup must pass Hibernate validation. Review existing auth ownership, creation/idempotency, edit, sharing, RSVP, guest and owned ceremony flows on the restored copy before rollout.

Never run both alternative baseline sequences. A nonempty unbaselined schema must fail migrate; do not bypass the failure with baseline-on-migrate. Do not enable a shared profile that points normal tests at development.

## Failure, drift and forward fixes

- Modified/missing/duplicate/failed migrations: stop deployment, preserve history and logs, compare the release artifact with approved checksums. Restore accidentally changed migration files from their released artifact; genuine changes belong in a new migration after V007. Do not edit applied scripts, clear history, turn off validation or run automatic repair.
- Structural drift despite valid history: stop; Flyway checksum validation does not compare every live table definition. Use the strict structure inventory plus Hibernate/constraint tests and DBA review.
- Partial MySQL DDL: DDL may commit even if the migration subsequently fails. The negative test deliberately leaves a partial table plus failed history in a throwaway schema. On persistent data, stop traffic/migration retries, snapshot the damaged state, inspect every statement, and choose approved backup restoration or a DBA-reviewed forward recovery. Any necessary manual reconciliation/history repair requires a separate explicit approval; never use repair to conceal unknown structure.
- V005 recovery. If migration stops after adding the schedule version, capture the `wedding_events` column definition, `wedding_ceremonies` definition and Flyway history. Rehearse completing the missing DDL or restoring the matched checkpoint on an isolated copy, then validate the full V005 schema and history before bringing writers back.
- Rollback: use a verified matching DB+asset backup and compatible application release. For an application-only rollback after V005, retain the additive schema. Quiesce card-design edits for weddings with schedules during the rollback. The previous release creates a new wedding row during a card edit and has no schedule-copy logic. Additive changes can sometimes allow a previous reader, but Task 4 key-only records require a compatible reader. Do not blindly reverse DDL, remove history or delete asset files.

## CI and isolation responsibilities

CI: provision disposable native MySQL/Testcontainers, enforce exact URL + server datadir identity guards before DDL, run migrations, validation, no-op, negative, adoption and all backend regressions. Runtime startup ordering is covered by `FlywayStartupTests` with explicit opt-in against an empty disposable schema. No production credentials should be available in CI.

`DisposableMysql` permits only loopback 13307 task schemas and the recorded workspace `target` datadir. `AuthMigrationTests` and storage restore DDL now use that guard. Migration tests fail closed without an explicit isolated datasource. Existing ordinary integration suites still require a suitably isolated database; running unqualified `mvn test` against development is unsafe and is not recommended.

For this session, `scripts/SetupGenerationTestDatabase.java --storage` created a guarded disposable bootstrap schema. Then `FlywayMigrationTests` created fresh schemas using Flyway and wrote `target/task5-regression-url.txt`. All backend regressions were run against that Flyway-created schema, with test-only template fixtures. Reuse Task 3's native server provisioning instructions; never replace these URLs with development credentials or omit the guards.

Executed regression command pattern, after guarded setup and migration tests have exported the disposable URL:

```powershell
$schemaTestUrl = (Get-Content target/task5-regression-url.txt -Raw).Trim()
if ($schemaTestUrl -notmatch '^jdbc:mysql://127\.0\.0\.1:13307/invite_task5_fresh_[a-f0-9]+\?') { throw 'Not a disposable URL' }
.\mvnw.cmd -B "-Dspring.datasource.url=$schemaTestUrl" '-Dspring.datasource.username=root' '-Dspring.datasource.password=' test
```

The root/empty-password pair above is exclusively the isolated loopback test server, not a deployment credential recommendation. Each DDL-capable test independently rechecks the server identity. The temporary server was stopped after verification; restart only the verified disposable datadir to rerun these commands.

DBA/deployer owns target approval, backup/drift sign-off and one-time adoption. CI owns repeatable migration evidence. Application runtime retains `ddl-auto=validate` and no automatic repair/clean/baseline behavior. Migration files become immutable after release.

For a tracked V006 release, apply V007 to a restored disposable copy first. V007 creates the Studio draft and operation table. Confirm it is initially empty and validate the original invitation, generation, ceremony, message and video tables against the checkpoint.
