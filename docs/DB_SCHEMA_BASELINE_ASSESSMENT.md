# Database baseline assessment

Inspected 16 November 2026 on `fix/flyway-database-migrations`, from clean `main` commit `026e0ea` (Task 4 merged). Read the Maven BOM, all 12 entity mappings, base SQL, manual V006–V012, Task 1–4 reports, datasource/profile settings, schema-changing tests and storage restore test.

## Actual database evidence

Read-only JDBC `SHOW CREATE TABLE`/`information_schema` inspection of `localhost:3306/invitemagic` found MySQL 8.4.11, all 12 Task 4 tables, and **no Flyway history**. A separately Flyway-created canonical schema was exported and compared using `SchemaInventory`: **STRUCTURAL_DIFFERENCES=[]**. Evidence: ignored `target/task5-live-schema.txt`, `target/task5-live-comparison.txt`, `target/task5-canonical-schema.txt`. No customer rows, tokens, hashes, paths or credentials are included in these structure exports. No live DDL/baseline/migration was run.

This supersedes Task 4's earlier point-in-time observation that its SQL was unapplied. V012 is now structurally present; this session did not apply it. Without historical migration bookkeeping we can establish structural equivalence, not who ran a script or when.

## Canonical schema and historical script mapping

| Historical source | Verified structures present | Flyway mapping |
|---|---|---|
| `db/mysql-queries.sql` | customers; wedding_events -> customers; templates; invitations -> events/templates | V001, excluding CREATE DATABASE/USE and template INSERT |
| V006 | user_accounts, unique binary login and customer, customer FK, role CHECK | V001 |
| V007 | invitation_share_links, unique binary token hash, invitation/actor FKs, active-link index | V001 |
| V008 | invitation_rsvp_settings and invitation_rsvps, invitation FKs, party/count CHECKs, time index | V001 |
| V009 | nullable submission_key_hash, unique (invitation_id, submission_key_hash) | V001 |
| V010 | invitation_guests, seat CHECK, optimistic version; share/RSVP guest FKs, unique RSVP guest | V001 |
| V011 / Task 3 | invitation_generation_operations, customer/key and invitation uniqueness, recovery index, state/attempt CHECKs | V001 |
| V012 / Task 4 | invitation PNG/PDF keys + indexes; invitation_asset_versions with three FKs/checks/lifecycle indexes; asset_maintenance_audit | V002 |

All manual files remain byte-for-byte historical references outside Flyway's active location. Old scripts must not be replayed during adoption. New managed SQL includes explicit InnoDB/utf8mb4_unicode_ci table defaults and preserves binary ASCII hashes/keys, binary UTF-8 login, nullable legacy references, no-action FK deletion semantics, and legacy defaults/nullability/lengths. Existing TIMESTAMP defaults and DATETIME(6) application instants are preserved; use UTC JDBC/session settings. No schema tightening or business data rewrite was introduced.

Java enums remain string-backed where already used. Generation state CHECK restricts PROCESSING/GENERATED/FAILED; invitation status remains the historical VARCHAR contract. RSVP CHECK enforces response/count combinations; guest seats/settings limits and unique submission/guest response constraints remain intact. Guest/share/RSVP same-invitation ownership is enforced in existing services, **not** by new composite database constraints. Do not infer tenant authorization from individual FKs; regression tests exercise service ownership checks.

## Chosen topology

- `V001__canonical_pre_storage_schema.sql`: fresh schema through V011 (10 tables). No seed data.
- `V002__immutable_asset_storage.sql`: additive V012-equivalent storage upgrade (12 final tables).
- Fresh empty schema: migrate both.
- Verified schema through V011: explicit operator baseline **1**, then migrate V002.
- Verified Task 4 schema: explicit operator baseline **2**, then migrate (currently no-op).
- Partial/other state: **stop**. Do not guess a version, enable automatic baseline, replay all ALTER scripts, or repair checksums.

V001/V002 are ordinary versioned SQL migrations, not Flyway `B` baseline migration files. Explicit `baseline` records an adoption marker and skips versioned SQL up to that marker; it does not execute or verify the skipped DDL. Therefore structural comparison and sign-off are required **before** baseline. A baseline marker has no historical SQL checksum proof; future migrations receive checksums.

## Differences and adoption risks

The populated database and fresh install have equivalent reviewed structure; data intentionally differs. New fresh schemas have **zero templates**. Catalog reference data is owned by deployment/product configuration and must be separately reviewed for installed allowlisted SVGs (ROYAL_GOLD is available); no customer data or invented designs are shipped in Flyway SQL. Tests insert ROYAL_GOLD only in disposable schemas.

`SchemaInventory` compares normalized MySQL SHOW CREATE definitions, covering columns/defaults/nullability, collations/engine, constraints and indexes; it excludes Flyway history and changing AUTO_INCREMENT sequence values. It is deliberately strict and can flag harmless metadata formatting/index-name differences on other MySQL versions. Compare on the supported version and investigate differences; do not weaken the check merely to adopt. It inventories base tables, not triggers/routines/events/grants/views; DBA review of those objects remains required. Flyway validation checks migration history/checksums, not arbitrary live DDL drift.

Pending approval: verified backups/restore, exact server/catalog/account identity, current structure recheck, baseline 2 on this specific database, and later runtime enablement. This assessment authorizes none of those writes.
