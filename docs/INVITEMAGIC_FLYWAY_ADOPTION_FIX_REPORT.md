# InviteMagic Flyway adoption and Task 8 catalog recovery

9 December 2026 · Local MySQL 8.4.11 · Spring Boot 4.1.2 · Flyway 12.4.0

**Version 9 is the baseline candidate once the missing V008 composite foreign key and its supporting index are restored and a new comparison shows zero differences.** The current schema needs that repair before adoption. Both V009 personalization tables are already present. The two Task 8 designs are missing from the local template catalog.

## Root cause

- The original Flyway integration (`d1dd7c1`) deliberately made application migration opt-in. Existing databases had been provisioned using manual SQL, so the runbook required checking target identity and schema, verifying a database and asset restore, and obtaining explicit approval before creating a baseline. Deployment readiness (`90a052a`) kept runtime Flyway disabled in the production profile so a separate release job owns migration. The prior local baseline recommendation of 2 describes the Task 4 snapshot. [Original implementation report](REMEDIATION_05_FLYWAY_REPORT.md) · [Adoption runbook](FLYWAY_ADOPTION_RUNBOOK.md) · [Deployment runbook](INVITEMAGIC_DEPLOYMENT_RUNBOOK.md)
- Hibernate `ddl-auto=validate` checks the mapped schema required at startup. It does not require Flyway history, enforce complete DDL equivalence or check catalog rows. Flyway checksum validation, in turn, checks migration history and resolved files. Compare actual MySQL structure independently. The current local table definitions are consistent with V009 except for the V008 relationship below. The database provides no recorded migration provenance for how the schema reached this state.
- Advanced controls depend on the selected card code and, in `BOTH` mode, the exact cinematic code and version. `/api/v1/studio/capabilities` supplies the bundled capability configuration. `/api/v1/templates` supplies active database templates with their available artwork. V009 creates photo metadata and accepted settings tables. The reference SQL supplies the premium card catalog. [Studio capability endpoint](../src/main/java/com/invitemagic/studio/StudioController.java) · [Control matching](../frontend/src/features/studio/DesignPersonalization.tsx) · [Design capabilities](../src/main/resources/personalization/designs-v1.json) · [Reference catalog](../src/main/resources/db/reference/premium-template-collection.sql)

## Migration audit

Flyway resolves `classpath:db/migration` only. The active sequence is contiguous and independently validated on native MySQL. The older scripts under `db/manual`, the original `db/mysql-queries.sql` and the SQL under `db/reference` have separate purposes.

| Active version | Schema or data effect | Local comparison |
|---|---|---|
| V001 | Canonical 10-table schema through manual V011. Creates customers, wedding events, templates, invitations, accounts, share links, RSVP settings/responses, guests and generation operations. Includes keys and checks. | All 10 tables exist. The changes to invitations and wedding events from later versions are present. |
| V002 | Adds nullable managed PNG/PDF keys and indexes while retaining historical paths. Creates asset-version and maintenance-audit tables. | Matches these changes. |
| V003 | Adds invitation language with default `en` and a check for `en` or `hi`. | Matches. |
| V004 | Adds invitation messages with an invitation/language unique key, FK and language/tone checks. | Matches. |
| V005 | Adds default-zero wedding schedule version plus ordered ceremonies with uniqueness and time checks. | Matches. |
| V006 | Adds admission, snapshots, jobs and stored video metadata with ownership/state constraints. Inserts the singleton admission row with ID 1. | All four definitions match. ID 1 exists. |
| V007 | Adds Studio drafts with revision, JSON, submission-state checks and ownership relationships. Inherits database charset and collation. | Matches with `utf8mb4_unicode_ci` as the database default. |
| V008 | Adds microsite drafts and immutable publications, including the final composite FK from active publication to the same invitation's publication. | Both tables exist. The final FK and its index are absent from `wedding_microsites`. |
| V009 | Adds draft-scoped photo metadata and accepted invitation settings with photo/invitation FKs, size checks and indexes. | Both definitions match. Neither table had rows at inspection. `V009__studio_personalization.sql` was already in the Task 8 working tree at audit start. |

| Historical or reference script | Audit finding |
|---|---|
| `db/mysql-queries.sql` | Legacy starter creates/selects a named database, creates four initial tables and seeds templates. Use the canonical Flyway path for fresh provisioning. |
| Manual V006 | Creates user accounts, one customer per account and the role constraint. Folded into Flyway V001. |
| Manual V007 | Creates revocable share links and owner/token relationships. Folded into V001. |
| Manual V008 | Creates RSVP settings and responses with response/count checks. Folded into V001. |
| Manual V009 | Adds nullable RSVP submission hash and per-invitation unique key. Folded into V001. |
| Manual V010 | Creates guest records with seat count checks and invitation FK, adds guest FKs to share links and RSVPs, and enforces one RSVP per guest. All of this is in Flyway V001 and the local definitions match. |
| Manual V011 | Adds generation operations, invitation uniqueness and customer-scoped idempotency. Folded into V001. |
| Manual V012 | Adds managed asset metadata, keys and maintenance audit. Equivalent to Flyway V002. |
| `db/reference/premium-template-collection.sql` | Inserts five missing premium codes. Duplicate-key handling preserves existing records and inactive choices. Run as a separately reviewed catalog change. |

## Local evidence and baseline

I inspected `127.0.0.1:3306/invitemagic` with JDBC read-only `SELECT` and `SHOW CREATE TABLE`. The target reported MySQL 8.4.11, `utf8mb4/utf8mb4_unicode_ci`, 23 business tables and zero Flyway history tables. It showed no views or triggers and no routines or events visible to the inspection account. A privileged inventory and grant review remain release preflight steps. I compared definitions to the same MySQL patch level from V001 through V009. The comparator excludes changing auto-increment counters and the Flyway history table. [Comparator](../src/main/java/com/invitemagic/database/SchemaInventory.java) · [Read-only inventory script](../scripts/InspectDatabaseSchema.java)

| Candidate | Canonical tables | Difference from local |
|---|---:|---|
| V001 | 10 | 13 additional local tables and later columns in invitations and weddings. |
| V002 | 12 | 11 additional tables and later columns in invitations and weddings. |
| V003 | 12 | 11 additional tables and the later wedding schedule version. |
| V004 | 13 | 10 additional tables and the later wedding schedule version. |
| V005 | 14 | 9 additional tables. |
| V006 | 18 | 5 additional tables. |
| V007 | 19 | 4 additional tables. |
| V008 | 21 | 2 additional V009 tables and the missing microsite FK/index. |
| V009 | 23 | One differing table. All other table definitions match. |

The exact difference is foreign key `fk_microsite_active_publication` from `wedding_microsites(invitation_id, active_publication)` to `wedding_microsite_publications(invitation_id, id)`, and the InnoDB supporting index on the referencing columns. The referenced unique key already exists. At inspection, two of two sites had active pointers, both matched publications for the same invitation, and there were four publication rows. This is evidence that the FK is currently eligible to be added, subject to a repeat check with writes quiesced. Verify the restored copy's **full** V009 definition after the repair before approving the baseline. Earlier baselines would leave Flyway attempting to recreate existing structures. A baseline of 9 today would skip the missing constraint. Manual numbering, including V010 and V012, belongs to the historical path.

Within the 22 local invitations, 17 rows have both legacy path columns populated and five have both managed key columns populated. No row has both pairs. The filesystem contents and recoverability of actual customer assets were outside the read-only database inspection. A repeat inventory after verification produced the same output hash and still showed no Flyway history. [Local aggregate inspection](../target/flyway-adoption/local-summary.txt) · [Disposable version comparison](../target/flyway-adoption/compare.log)

## Task 8 availability

The local catalog contains active `BOTANICAL`, `ROYAL_GOLD` and `ROYAL_MAROON`. All five premium card rows are absent, including both cards with advanced controls.

| Supported card | Combined-format video | Task 8 behavior |
|---|---|---|
| `FLORAL_ROMANCE_CARD` | `FLORAL_ROMANCE_01`, version 1 | Palette, font, monogram, family lines and private couple photo/crop. |
| `BLACK_GOLD_CARD` | `BLACK_GOLD_01`, version 1 | Palette, font, monogram and family lines. |

Royal Palace, Divine Heritage and Modern Elegance become available after the seed and follow their existing designs. On the disposable server, the same V009 backend was ready with just the legacy fixture template and returned HTTP 400 for a Floral preview. Applying the reference SQL alone exposed all five premium cards and changed the Floral preview to HTTP 200 without restarting Spring. The browser then exercised the installed catalog and Task 8 controls. For combined output, the deployed renderer must also report available with the appropriate template revision. Older frontend or backend artifacts can lack the capability UI or endpoint, so validate both artifacts during rollout. [Task 8 release notes](INVITEMAGIC_TASK_8_ADVANCED_PERSONALIZATION_REPORT.md)

## Approval-gated adoption procedure

1. Record the reviewed release, checksum of its exact migration artifact, expected server UUID, host, port, catalog and migration account. Inspect the target's current history, schema, grants and non-table objects. Stop if the target differs from the evidence below or already has history. Handle a tracked target through its own history and release review.
2. Quiesce traffic and all writers, including Studio, video/generation workers, cleanup, backfill and schedulers. Capture a consistent database checkpoint with the history state and all database objects. Capture the paired asset roots with original legacy path mappings, managed invitations and manifests, staging/ready data, private couple photos, videos and in-flight attempt files. Record checksums and recovery coordinates. Restore to an isolated copy, compare key row counts and relationships, and verify representative legacy and key-based PNG/PDF bytes, published microsites, guest links and RSVP data. Record recovery time and the recoverable point before signing off. [Storage restore runbook](REMEDIATION_04_STORAGE_RECOVERY.md)
3. On the restored copy, and again on the quiesced local target, run the following read-only preflight. Require zero unmatched pointers and the V006 admission row. Inventory the exact existing constraints and indexes with `SHOW CREATE TABLE`. If any pointer is invalid, preserve it for investigation and resolve ownership against the backup before continuing.

   ```sql
   SELECT DATABASE(), @@hostname, @@port, @@server_uuid, VERSION(), CURRENT_USER();
   SELECT @@SESSION.foreign_key_checks;
   SHOW CREATE TABLE wedding_microsites;
   SHOW CREATE TABLE wedding_microsite_publications;

   SELECT COUNT(*) AS invalid_active_publications
   FROM wedding_microsites AS site
   LEFT JOIN wedding_microsite_publications AS publication
     ON publication.invitation_id = site.invitation_id
    AND publication.id = site.active_publication
   WHERE site.active_publication IS NOT NULL AND publication.id IS NULL;

   SELECT COUNT(*) AS admission_row
   FROM cinematic_video_admission WHERE id = 1;
   ```

4. Rehearse this exact single-statement reconciliation on the restored copy. With specific authorization for target DDL, apply it only where the audit has confirmed this exact mismatch. Leave foreign-key checking enabled. Account for metadata locking and index build time in the maintenance window. Verify that the site/publication rows and pointers are unchanged and that the following comparison has zero differences against disposable V009. This SQL is the final statement already in V008 and belongs to the reconciliation step for this history-less database.

   ```sql
   ALTER TABLE wedding_microsites
     ADD CONSTRAINT fk_microsite_active_publication
       FOREIGN KEY (invitation_id, active_publication)
       REFERENCES wedding_microsite_publications(invitation_id, id);
   ```

   Export the canonical inventory with Flyway target 9 on a dedicated disposable schema. Compare the target with `scripts/InspectDatabaseSchema.java` using an explicitly supplied `schema.inventory.url` and `schema.inventory.expected`. Require `STRUCTURAL_DIFFERENCES=[]` and `HISTORY_PRESENT=false` before baselining. Record the location and checksum of the approved SQL set.
5. After the owner explicitly approves the baseline, use reviewed Flyway 12.4.0, the verified JDBC URL, a separate scoped migration account and secret store injection. Point Flyway only at the release's `db/migration` files. Use `baselineOnMigrate=false`, `cleanDisabled=true`, `validateOnMigrate=true`, `validateMigrationNaming=true`, `outOfOrder=false` and an empty ignore-pattern list. The following is the V009-only release sequence. Compare the results with the approved target before resuming traffic.

   ```powershell
   flyway -ignoreMigrationPatterns= -validateMigrationNaming=true info
   flyway -baselineVersion=9 '-baselineDescription=Verified V009 adoption' baseline
   flyway -ignoreMigrationPatterns= -validateMigrationNaming=true migrate
   flyway -ignoreMigrationPatterns= validate
   flyway -ignoreMigrationPatterns= -validateMigrationNaming=true info
   ```

   Query `SELECT installed_rank, version, type, checksum, success FROM flyway_schema_history ORDER BY installed_rank`. Expect a single successful `BASELINE` marker at 9, no checksum on that marker, and zero migrations executed by `migrate`. A baseline records an adoption boundary. Archive the preflight evidence because no V001–V009 SQL rows or checksums are reconstructed for that target. A fresh V009 install should have nine successful SQL rows with checksums.
6. Under separate catalog change authorization, review `db/reference/premium-template-collection.sql` against existing codes, IDs, names and activation state. Deploy matching artwork and manifests and run the seed. Compare before/after catalog rows, verify templates remain linked to existing invitations, and record inserted IDs for rollback. A pre-existing inactive row requires a deliberate activation decision.
7. Start the reviewed binary with Flyway disabled and Hibernate validation. Confirm readiness and an asset readability check. Through a browser on the restored copy, check catalog images, Floral photo upload and crop, Black & Gold styles, private review and downloads, combined-format film if enabled, and representative legacy/managed invitation views. Check ownership isolation and existing public microsite, sharing and RSVP behavior. Resume writers after sign-off on database, assets and browser evidence.

## Environment configuration

| Environment | Flyway and datasource | Schema and catalog |
|---|---|---|
| Existing local development | Shared defaults keep Flyway disabled. Development JDBC defaults to loopback MySQL on 3306 and credentials come from environment or ignored local configuration. Use a separately authorized migration identity for adoption. | Keep Hibernate validation and the existing private asset roots. Compare before approval, reconcile and explicitly baseline once, then use the versioned release process. |
| Fresh development | Provision an isolated, empty MySQL 8.4 database. Run the CLI or explicitly enable `SPRING_FLYWAY_ENABLED=true` for that datasource. Use a separate root for private test assets. | Run all migrations, then install the required reference catalog and any explicit dev fixtures. |
| Test and CI | Use verified disposable MySQL 8.4. The guarded bootstrap migrates fresh schemas. Integration contexts use Flyway disabled against that verified fixture. The startup test explicitly enables it against its own empty fixture. The CI script provisions isolated MySQL and points container smoke at the fixture. | Keep `ddl-auto=validate` and `spring.sql.init.mode=never`. Verify migration checksums, the no-op second run, upgrade paths, and schema drift. Seed test data explicitly. |
| Production | Keep Flyway disabled in `storage-production` and `.env.example`. Use `INVITEMAGIC_JDBC_URL` with verified TLS, scoped runtime DML credentials and a separate single-run deployment migration identity. | Validate exact release files/history, run the migration job before app startup, and verify persistent roots and catalog separately. Inspect production independently before selecting any baseline. |

The shared Flyway configuration restricts locations, validates naming and checksums, disables implicit baselining and clean, rejects out-of-order migrations and clears the default ignore patterns. I explicitly disabled the Spring SQL initializer so that SQL provisioning remains in the reviewed migration and reference-data paths. I updated both operational runbooks and added a regression for the exact missing FK shape, including MySQL's rejection of a cross-invitation pointer, restoration to canonical V009, explicit baseline 9, no-op migrate and preservation of sample legacy/managed references and an active publication. The existing catalog regression checks repeatable installation and preservation of inactive entries. [Runtime configuration](../src/main/resources/application.properties) · [Migration regressions](../src/test/java/com/invitemagic/database/FlywayMigrationTests.java)

## Verification

| Check | Result |
|---|---|
| Native MySQL migration and schema comparison | V001–V009 ran on fresh disposable MySQL 8.4.11, validated and produced a no-op repeat. All nine intermediate schema versions were compared. The only V009 difference was the composite FK/index described above. |
| Migration and startup regressions | All 12 migration tests and the Boot startup test passed, including the synthetic drift repair and explicit adoption rehearsal. |
| Full Maven verify | 179 passed, 3 skipped, zero failures. The skipped cases require Windows symlink privileges (two) or the optional premium media benchmark flag (one). The final run supplied explicit FFmpeg and FFprobe paths after the initial run reported missing encoder prerequisites. All three real-encoder tests passed on the final run. [Maven verification log](../target/adoption-final-verify.log) |
| Packaged Spring Boot | The `storage-production` profile used disposable MySQL and disposable private roots. HTTP readiness succeeded with Hibernate validation. FFmpeg 9 was ready. |
| Catalog before and after | One legacy fixture card before seed. Six active cards and a successful Floral preview after seed. |
| Playwright Chromium against packaged Spring Boot | Four scenarios passed. Desktop English and mobile Hindi Floral Romance saved photo/crop and styling, reviewed and generated private cards and films. The catalog scenario verified six entries, image loading, keyboard navigation, and Hindi mobile filters. The Black & Gold scenario verified its curated render settings and portrait rejection via API against the same server. [Browser log](../target/flyway-adoption/browser.log) |
| Frontend | ESLint and TypeScript passed. Vitest passed all 49 tests. The Vite rebuild matched all three browser-tested static entry files byte for byte. |
| Actual customer restore and post-adoption verification | Pending approval and a verified database/asset checkpoint. Rehearsal fixtures used synthetic data. Local and production data, invitation files and Flyway history were outside the write scope. |

## Rollback

- Before baselining, stop the rollout if the repair, integrity queries or structural comparison disagree. Preserve schema snapshots and logs. Check the actual FK and index state after an interrupted MySQL operation. On the reviewed shape, the FK is additive and can stay in place while the application remains on the previous release. If reverting the DDL is required, review it on the isolated copy with the checkpoint before changing the target.
- After baselining, revert to a known compatible binary with runtime Flyway disabled if the startup or smoke test fails. Preserve history and the additive schema when rolling back only the application. If a migration or its recovery leaves uncertain database state, stop writers and preserve evidence. A DBA should choose between a rehearsed forward fix and restoring the matched database and asset checkpoint. Obtain explicit approval before a restore that could lose writes accepted after the checkpoint.
- After catalog installation, retain existing rows, IDs, and activation choices. If the new entries must be withdrawn, review usage and change only the activation flags of the recorded newly inserted rows if compatible. Preserve rows and assets referenced by existing invitations, publications and drafts.
- After Task 8 traffic, hold outstanding schema-2 film jobs and pause edits to personalized cards before a downgrade. Preserve the compatible renderer, V009 tables, private couple photos and generated files. Key-only records require a Task 4-compatible reader. Rehearse recovery on isolated roots and verify checksums, historical asset access, ownership and sharing before cutover.

No baseline was executed against the existing database. Migration scripts were left intact. There were no commits or pushes.
