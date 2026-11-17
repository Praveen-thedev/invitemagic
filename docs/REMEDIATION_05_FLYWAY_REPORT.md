# Remediation 05 — Flyway implementation report

16 November 2026. Branch `fix/flyway-database-migrations`, based on clean integrated `main` commit `026e0ea`. Tasks 1–4 were present, including the merged durable storage changes. No commit, push, live migration/baseline/repair/clean, persistent business-data mutation or existing invitation-file deletion was performed.

## Implemented strategy

Spring Boot 4.1.2's local dependency BOM manages Flyway **12.4.0**. Added `spring-boot-starter-flyway` and `flyway-mysql` without version overrides. Maven resolved `spring-boot-flyway` 4.1.2, core/MySQL 12.4.0, and existing MySQL Connector/J 9.7.0. Evidence: `target/task5-dependencies.log`. Compilation succeeded. Repository metadata lookups emitted optional-feed HTTP 401 warnings, but artifacts resolved and the build succeeded.

Flyway remains **disabled** in shared defaults. Hibernate `validate` is preserved. Automatic baseline is false, clean disabled, out-of-order false, migration naming and pre-migrate validation enabled. Empty ignore patterns ensure an absent latest migration cannot silently pass as an ignored future version.

Active location: `classpath:db/migration` only:

- V001: schema through manual V011, excluding database selection/creation and template inserts.
- V002: additive Task 4 storage, equivalent to historical V012.

No old manual script was changed or added to Flyway's active location. The version numbers intentionally describe a new managed lifecycle, not the old manual numbering. Ordinary SQL `V` files were chosen, not Flyway baseline-migration `B` files.

Fresh install migrates 001/002. A verified V011 database may explicitly baseline at **1**, then migrate V002. A verified Task 4 database may explicitly baseline at **2**, then migrate (currently a no-op). Explicit baseline is an operator-approved history adoption, not a schema validator. No baseline action was run against development.

## Actual current database and drift evidence

The read-only development snapshot found MySQL 8.4.11, **12 application tables including Task 4**, and **no schema history table**. The earlier Task 4 report's unmigrated observation is now stale; this session did not apply V012. Comparing the current schema with a fresh Flyway-built canonical schema returned:

```text
STRUCTURAL_DIFFERENCES=[]
HISTORY_PRESENT=false
```

See [schema assessment](DB_SCHEMA_BASELINE_ASSESSMENT.md) for table/script mappings and [adoption runbook](FLYWAY_ADOPTION_RUNBOOK.md) for rollout. The proposed development adoption version is therefore **2**, pending a new identity/backup/structure check and explicit approval. Structural equivalence is not evidence of when/who applied historical SQL.

`SchemaInventory` compares MySQL table definitions including indexes, FKs, CHECKs, types, defaults, engine and collation, excluding changing sequence counters and Flyway history. It reports differences without changing schema. Flyway checksum validation and Hibernate type validation are complementary checks, not substitutes for complete structural comparison. Views/routines/triggers/events/grants and arbitrary DBA data changes remain separate review work.

## Isolation and automated evidence

Writes occurred only in generated `invite_task4_*` bootstrap/restore and `invite_task5_*` schemas on a separate loopback **13307** MySQL process, whose datadir is verified against a recorded path inside workspace `target`. The development datasource on 3306 was used only for SELECT/SHOW structure inspection. No real rows were copied; adoption fixtures were synthetic.

`DisposableMysql` validates both exact JDBC URL grammar and `@@datadir` before test DDL. New migration tests refuse to run without explicit isolated datasource properties. `AuthMigrationTests` now guards its historical compatibility DDL; `AuthTestInitializer` verifies database identity before loading shared backend integration contexts. The restore test uses the same guard and includes Flyway history if present, preserving its schema/history checkpoint along with all application tables. No persistent restore or cleanup operation was performed.

Commands actually run (all write-capable tests supplied guarded datasource overrides):

| Command / check | Result |
|---|---|
| `mvnw -B -DskipTests compile dependency:build-classpath -Dmdep.outputFile=target/task5-classpath.txt` | PASS; `target/task5-compile.log` |
| `mvnw -B -DskipTests compile` after inventory implementation | PASS; `target/task5-compile-final.log` |
| `java --class-path <CP> scripts/InspectDatabaseSchema.java` | PASS read-only inventory; `target/task5-live-schema.txt` |
| Same with `-Dschema.inventory.expected=target/task5-canonical-schema.txt` | PASS no differences; `target/task5-live-comparison.txt` |
| `java --class-path <CP> scripts/SetupGenerationTestDatabase.java --storage` | PASS disposable bootstrap only; `target/task5-disposable-setup.log` |
| `mvnw -B <isolated datasource> -Dtest=FlywayMigrationTests,FlywayStartupTests test` | PASS 5 tests; `target/task5-migrations-final.log` |
| `mvnw -B <Flyway-created isolated datasource> test` | PASS **116 total, 114 passed, 2 skipped**, zero errors/failures; `target/task5-full-regression.log`, 3:22 |
| Final full regression after shared context guards and history-preserving restore | PASS **116 total, 114 passed, 2 skipped**; `target/task5-final-regression.log`, 2:05 |
| Additional `-Dtest=FlywayStartupTests test` | PASS 1 test, including assertion that Boot clears future/missing ignore patterns; `target/task5-boot-config-verification.log` |
| `mvnw -B dependency:tree -Dincludes=...` | PASS managed dependency versions; `target/task5-dependencies.log` |
| Frontend tests/build | NOT RUN this task: no API/frontend changes. Task 4 evidence is historical, not a new execution claim. |
| Persistent deployment/adoption, production backup/PITR, distributed migration rollout | NOT RUN; approval/operational verification required. |

Coverage:

1. Empty database executes two migrations, creates all 12 business tables, stores successful SQL checksums and validates; second migrate performs zero migrations.
2. Boot explicitly enabled on a new disposable database runs Flyway **before** Hibernate schema validation; full application startup succeeds. Defaults do not auto-enable migration.
3. A synthetic legacy schema from historical scripts is compared to V001 before explicit baseline 1. Only V002 runs afterward. Customers, accounts, templates, events, legacy invitation status/paths, guests, share links, RSVP settings/responses and generation operations survive unchanged. Task 4-equivalent clone baseline 2 gives a no-op.
4. FK/unique/CHECK/index assertions include invalid event FK, customer uniqueness, RSVP response/count validity, per-guest/submission uniqueness, token/actor/guest FKs and Task 3/4 identity/state/recovery/storage constraints. Existing service-level tenant ownership is unchanged.
5. Changed checksum, missing latest migration, duplicate version, nonempty unbaselined target, disabled clean, wrong datasource and missing CHECK drift are rejected/detected.
6. A deliberately failing MySQL DDL migration leaves a partial evidence table and failed history in a disposable schema; validate fails. No automatic repair/cleanup is attempted.
7. All existing Task 1–4/auth/sharing/guest/RSVP/edit/generation/preview tests ran on a Flyway-created disposable schema, using test-only ROYAL_GOLD fixtures.

Two skips are the existing Task 3 and Task 4 Windows symlink-privilege tests; they are not counted as passed. Run on a symlink-capable CI host. Expected failure-path WARN/ERROR logs from negative tests are not failed assertions. During implementation, the first migration test run exposed zero-padded history versions (`001`) and Flyway's default future-migration ignore behavior; both were corrected, then rerun successfully.

## Files added/modified

| File | Change |
|---|---|
| `pom.xml` | Boot-managed Flyway starter and MySQL module |
| `src/main/resources/application.properties` | Disabled-by-default Flyway safety settings; Hibernate validate retained |
| `src/main/resources/db/migration/V001__canonical_pre_storage_schema.sql` | Fresh canonical pre-storage schema, no reference/customer seed |
| `src/main/resources/db/migration/V002__immutable_asset_storage.sql` | Additive managed storage upgrade |
| `src/main/java/com/invitemagic/database/SchemaInventory.java` | Read-only structural snapshot/difference utility, no Spring bean or startup behavior |
| `scripts/InspectDatabaseSchema.java` | Read-only operator export/comparison without application startup |
| `src/test/java/com/invitemagic/database/DisposableMysql.java` | Fail-closed URL and server identity guard |
| `src/test/java/com/invitemagic/database/FlywayMigrationTests.java` | Fresh/adoption/constraints/history/negative/partial-failure tests |
| `src/test/java/com/invitemagic/database/FlywayStartupTests.java` | Explicit isolated migration + Hibernate startup ordering |
| `src/test/java/com/invitemagic/AuthTestInitializer.java` | Verify isolated datasource before shared backend contexts |
| `src/test/java/com/invitemagic/auth/AuthMigrationTests.java` | Guard old DDL compatibility test |
| `src/test/java/com/invitemagic/storage/StorageRestoreTests.java` | Shared isolation guard, restore history when present |
| Three Task 5 documents | Assessment, approval/runbook, this report |

No renderer, catalog/cache, invitation, auth, guest, share, RSVP, storage production workflow, endpoint contract or frontend source changes. Original manual migration files remain unchanged. Test outputs/databases are ignored artifacts; no schema dumps containing business rows were committed.

## Remaining risks and recommended rollout

1. Recheck the approved target immediately before adoption; a matching snapshot today is not permanent authorization. Back up metadata **including flyway_schema_history** and all immutable/legacy assets; restore them together. Fresh schemas require a separately reviewed template reference-data process.
2. MySQL DDL is not globally transactional. Restrict migration privileges and serialize releases; recovery needs reviewed forward fixes or backup restoration. Never fix drift by auto-repairing checksums or editing released migrations.
3. Flyway history does not establish all tenant invariants. Existing services enforce ownership across linked guest/share/RSVP rows; individual FKs do not add composite ownership guarantees.
4. CI provisioning and persistent-environment credentials/grants remain operational responsibilities. Only the local disposable MySQL path was exercised, not container/cloud/HA deployment or live CLI adoption.
5. Schema comparator is strict and MySQL-version-sensitive; it intentionally fails closed on unreviewed differences. Sequence positions and non-table objects require separate checks.

**Next human step:** review the baseline assessment and adoption runbook, verify a recoverable backup and target identity, then explicitly approve baseline **2** for the existing Task 4-compatible development database. Do not turn on shared startup migration as a shortcut. No approval-gated persistent action has been performed.

## References

Dependency versions were verified against the project's local Boot 4.1.2 BOM and resolved Maven tree. Safety behavior is consistent with [Flyway baseline-on-migrate documentation](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-baseline-on-migrate-setting) and [Flyway validation documentation](https://documentation.red-gate.com/flyway/reference/commands/validate); actual version behavior was tested on disposable MySQL.
