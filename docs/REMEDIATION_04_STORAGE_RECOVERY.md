# Remediation 04 — Durable invitation storage, retention and recovery

Implementation date: 16 November 2026. Branch: `fix/durable-invitation-storage`, created from the clean, integrated Task 3 commit `f0a7062`. No commit, push, live migration, historic path rewrite, cloud provisioning, or deletion of existing invitation files was performed. Destructive tests used disposable roots and a separate native MySQL process on loopback port 13307.

**Deployment prerequisite:** review and approve [V012](../src/main/resources/db/manual/V012__invitation_asset_storage.sql) before restarting this backend against an existing environment. The existing `ddl-auto=validate` is preserved. The development database has V011 but has NOT received V012; starting the new binary against it will fail schema validation until an approved migration is applied. Cleanup and backfill remain disabled by default.

## 1. Repository baseline and Task 3 dependency verification

Read H04/H03 in `ARCHITECTURE_AUDIT.md`, the Task 1–3 remediation reports, the attached Task 4 specification, current Git history/status, entity mappings, manual SQL, generation/edit services, renderer, template catalog/cache, auth configuration, all download routes, guest/sharing/RSVP integrations, frontend URL usage and existing tests.

Verified before changing publication:

- Tasks 1/2 were integrated into the committed Task 3 branch. No conflicts or unmerged entries existed.
- Task 3 provides durable customer-scoped idempotency keys, payload fingerprints, PROCESSING/GENERATED/FAILED operation state, attempt leases/fencing, bounded rendering, unique `.stage`/`.ready` directories, short transactions and a read-only reconciler.
- Baseline `ReliableGenerationTests,GenerationRequestTests`: **20 tests, 19 passed, 1 skipped**, zero failures/errors. The skip requires Windows symlink privileges.
- Existing editing uses rendering outside transactions, an owned-row lock, a snapshot conflict check, copy-on-write events, immutable output directories, and conservative unknown-commit handling.
- Live schema was inspected read-only: V011 exists; `png_path`/`pdf_path` exist; new stable-key columns did not exist. No live DDL was executed.

## 2. Before and after architecture

Before: invitation rows contained host-specific absolute paths. Creation and editing published different local directory layouts. Private/public controllers returned filesystem resources. Old versions were retained with no common lifecycle metadata.

After:

```mermaid
flowchart TD
  C[Private / generic share / personalized guest controllers] --> A[Existing ownership or scoped token authorization]
  A --> D[Detached authorized invitation reference]
  D --> F[StoredInvitationFiles]
  F --> S[InvitationAssetStore]
  F --> L[Confined legacy resolver]
  S --> V[LocalAssetStore: private persistent volume]
  G[Task 3 staging / existing edit rendering] --> P[AssetPublication: validate and copy immutable pair]
  P --> S
  P --> M[Short transaction publishes keys and checksums]
  M --> DB[(MySQL: invitations + version lifecycle)]
  O[Explicit operator tooling] --> I[Bounded inventory / backfill / retention]
  I --> DB
  I --> S
```

`InvitationAssetStore` exposes immutable put, verified open, stat and exists. Privileged version deletion is package-private on the local adapter, invoked by the gated maintenance service. No HTTP maintenance endpoint, scheduler, object-store dependency or new application dependency was introduced.

## 3. Key schema, integrity and authorization

- New keys: `invitations/<canonical-lowercase-UUID>/card.png` and `card.pdf`. They contain no customer identifiers, names, JWTs, share tokens or user filenames.
- `AssetKey` rejects every other grammar, including absolute paths, drive/UNC paths, NUL, encoded traversal, alternate streams, extra separators and `..`.
- Metadata includes version, kind/content type, byte length and SHA-256. Forced sidecars carry all fields; V012 stores lengths/checksums/version state in MySQL. No keys or paths were added to response DTOs.
- Input is bounded by byte and pixel limits, PNG decoding and one-page PDF parsing. The adapter is idempotent for identical bytes; conflicting occupied keys fail. A deleted version has a durable tombstone and cannot be recreated in place.
- The root is canonical, component symlinks are rejected, and canonical version directories must remain inside/equal to the expected root paths. Managed HTTP reads hash the same open descriptor subsequently streamed, compare its manifest with DB metadata, and close on response completion or request destruction.
- `PrivateAssetAccess` queries by invitation ID **and authenticated customer ID**, returning 404 for another customer. `InvitationShareService.fileReference` uses the existing scoped token hash, generated state, expiry, revocation and guest-deletion checks. Only then does `AuthorizedAssetDownloads` open the asset.
- A key is never accepted from an HTTP request as an authorization credential. Public and private PNG/PDF URLs remain unchanged. Generic tokens cannot become guest tokens or vice versa.

Managed bodies are streamed with explicit content type/length and fixed download names. Legacy bodies use bounded validated byte resources. Managed downloads return a complete 200 response; HTTP byte-range optimization is not provided by the pinned `InputStreamResource` path. Browser image/PDF and frontend integration regressions passed; range/HEAD behavior beyond these contracts is not claimed as tested.

## 4. Legacy inventory and compatibility

Actual read-only inventory output:

```text
Bounded read-only legacy inventory (maximum 1000 rows): {PDF_LEGACY_VALID=17, PNG_LEGACY_VALID=17}
Repeated legacy references: 0
```

All 34 references were confined to the existing `uploads` root and parsed successfully. The pre-V012 helper, `scripts/InventoryLegacyAssets.java`, performs SELECT-only bounded inspection and emits counts, never credentials or paths. Output: `target/task4-live-validated.log`. This is a point-in-time inventory, not a continuing guarantee.

Read order: use a populated stable key, otherwise the approved legacy resolver. A broken stable key fails closed; it does not silently fall back to stale legacy bytes. Historic columns and original files remain untouched.

`app.assets.legacy-original-root` identifies the approved historic absolute prefix. `app.assets.legacy-root` is its current read location. Restore can remap that prefix to a different host/volume without rewriting DB paths. Windows original prefixes compare case-insensitively; suffix traversal, malformed separators, stream/drive syntax and symlinks are rejected. Production requires explicit provisioned roots. The legacy inventory helper accepts equivalent `-Dstorage.inventory.legacy-root` and `-Dstorage.inventory.original-root` overrides.

`StorageMigration` supports one-row dry run and explicitly enabled apply:

1. Read a detached GENERATED snapshot and validate both old files.
2. Derive a deterministic opaque version from row ID plus both content hashes.
3. Reserve quota/lifecycle metadata; copy and verify both objects outside DB transactions.
4. Lock the owned invitation, compare its entire original snapshot, and publish keys/checksums plus a MIGRATED audit entry in one short transaction.
5. Retain old paths and original files. Retries validate/reuse exact copies. Incomplete key pairs or concurrent edits require review rather than blind overwrite.

The inventory pages invitations and version records using independent cursors, counts shared references, distinguishes missing/corrupt/legacy/migrated references, reports pending operations and samples loose unmanaged version directories. Unknown objects and Task 3 stage/ready outputs are held for operator review, never automatically adopted or deleted. The filesystem sample is bounded and is not an exhaustive recursively paginated disk crawler.

## 5. Publication, durability and uncertain commits

Initial creation retains the Task 3 state machine. A version reservation commits first; both validated files are copied to unique immutable managed keys outside a DB transaction; both objects are verified; only then does the existing fenced transaction publish both keys and GENERATED together. Retries reuse the same ready-pair identity. The generation operation and invitation identity are unchanged.

Editing retains the existing snapshot/row-lock and event-copy semantics. Its successful transaction publishes a new version. Old stable versions retire only when no invitation references them; old legacy paths remain verbatim. Failure before publication cannot expose a half-pair. Known failed edit/backfill preparations may be retired; ambiguous/PREPARING state is held.

The local adapter forces file content and manifests before rename and attempts directory flushes for objects and namespace creation. In-process striped locks plus per-version filesystem leases serialize cooperating writers. Exact-content replay can finish a missing manifest after an interrupted copy. There is **no atomic transaction spanning MySQL and the filesystem**.

Windows NTFS commonly rejects opening directories for `force`; this is counted by `invitemagic.storage.directory.force.unsupported`. The adapter therefore offers forced file data with best-effort directory durability on such platforms, **not a proven power-loss guarantee**. POSIX directory flushing is attempted too; network filesystem semantics and sudden power loss were not tested. Production needs a verified persistent volume, host/storage monitoring and backups.

An uncertain publication retains blobs, reservations and source evidence. Task 3 re-reads durable operation state, returning an existing result or allowing fenced lease recovery with the same idempotency key. The reconciler recognizes a managed ready-version UUID after moving a volume even if its old absolute provenance path differs. No failed/uncertain commit triggers immediate managed-file deletion.

## 6. Retention proposal and apply safeguards

Proposed policy: 30 days after a managed version becomes unreferenced/RETIRED. Policy approval is still required. Asset retention is separate from guest/contact erasure and share/RSVP/history retention; this change deletes none of those records.

Default limits: 100 rows per scan (configurable up to 500), nominal 5-second scan/apply budget, at most 5 approved version deletions per invocation (up to 20). Each individual filesystem/JDBC call can exceed the nominal scan deadline; this is not hard I/O cancellation. Task 3 staging inspection is separately capped at 100 directories. There is no continuously running deletion loop or automatic retry flood.

Representative decision output from tested fixture states (UUIDs abbreviated):

```text
Decision[version=<current>, reason=REFERENCED, candidate=false, ageSeconds=0, bytes=<pair size>]
Decision[version=<pending>, reason=PENDING_OR_AMBIGUOUS, candidate=false, ageSeconds=0, bytes=<pair size>]
Decision[version=<recent retired>, reason=RETENTION_GRACE, candidate=false, ageSeconds=0, bytes=<pair size>]
Decision[version=<aged retired>, reason=AGED_UNREFERENCED, candidate=true, ageSeconds=<age>, bytes=<pair size>]
```

These illustrate actual asserted classifications, not a claim that live customer assets were marked as candidates. Dry-run scan results include key/version, reason/reference state, age and estimated pair bytes through `StorageRetention.Decision`; inventory separately reports corrupt references. No raw token/contact information is printed.

Apply requires **both** `app.assets.cleanup-enabled=true` and a non-sensitive approval/ticket reference, plus an explicit bounded list of canonical version UUIDs. Configuration/ticket checks are operational safeguards, not a new cryptographic authorization system; only trusted OS operators may invoke this internal tool.

Deletion sequence:

1. Acquire root-wide filesystem maintenance lock: one cooperating worker per root/JVM cluster.
2. Lock the durable version row; recheck all PNG/PDF invitation references, generation state and grace immediately before claiming deletion.
3. Mark DELETING and commit. Every application publisher/backfill locks this same row and refuses DELETING/DELETED versions, preventing resurrection or concurrent publication into a deletion candidate.
4. Obtain an exclusive filesystem lease without waiting. Active verified streams hold shared leases and cause IN_FLIGHT_HOLD; a retry can resume after close. Striped locks also protect streams closed on another thread.
5. Force a local tombstone, delete only the four known managed object/manifest names, retain lease/tombstone markers, record actual reclaimed bytes and audit the outcome. Errors remain retryable DELETING holds.

Referenced, PREPARING, pending/failed/ambiguous generation, recent and unknown/unmanaged objects are held. A published-but-unreferenced row starts its grace on an approved claim rather than being immediately deleted. Missing/corrupt current assets are alerted and held, not marked recovered or deleted. Legacy files, `.stage`/`.ready` directories and unknown loose objects are **never deleted by this tool**, even in apply mode. This intentionally conservative initial implementation trades reclamation completeness for safety.

Tests proved stale dry-run plans are rechecked, competing publication is fenced, current downloads survive cleanup of old versions, active streams pin bytes, default-disabled cleanup refuses action, and dry run changes neither files nor audit records. Apply-mode test deletions were exclusively test-created temporary files.

## 7. Deployment, quotas and monitoring

The new `storage-production` profile requires:

```text
SPRING_PROFILES_ACTIVE=storage-production
INVITEMAGIC_ASSET_ROOT=<absolute provisioned private persistent root>
INVITEMAGIC_LEGACY_ROOT=<absolute approved legacy read root>
INVITEMAGIC_LEGACY_ORIGINAL_ROOT=<historic absolute prefix>
```

On the current host, the existing legacy root resolves to `D:/Projects/invitemagic/uploads`; do not move it or set a different historic prefix without an approved deployment plan. New managed assets and generation/edit staging use `app.assets.root`. Normal development retains the existing `app.storage.location` fallback for compatibility; relative roots produce a warning. Strict deployment rejects relative, missing, unreadable/unwritable roots and unsupported adapters. Provision mounts/ACLs outside the app; do not put storage under a public static directory. Use the service account as the only writer; hostile local root replacement is outside the adapter's trust boundary.

`app.assets.customer-quota-bytes=0` disables quotas by default. A positive value serializes per-customer reservations under a customer row lock and charges all non-DELETED managed versions, including retained/prepared versions. Failed cleanup does not release quota prematurely. Legacy/stage bytes are not included: monitor physical capacity separately. Quota rejection prevents a new reservation, never an existing valid download. Task 3's existing minimum-free-space/render limits remain in force.

Metrics registered with the existing Micrometer registry:

- `invitemagic.storage.usable.bytes`: volume free bytes (negative means probe failure).
- `invitemagic.storage.put.success`, `read.failed`, `checksum.mismatch` and `directory.force.unsupported`.
- `invitemagic.storage.retention.scanned`, `attempts`, `skipped`, `errors`, `outcome{result}` and `bytes.reclaimed`.
- `asset_maintenance_audit`: durable claims, skips, migration completions and deletion outcomes, with approval reference, time and actual byte count.

Do not expose Actuator metrics publicly; no exposure/security configuration was weakened. Alerting infrastructure was not provisioned. Suggested operator alarms: physical usage >80%/90%, free bytes below generation reserve, any checksum mismatch, sustained failed reads/storage puts, generation failures/expired leases, old PREPARING/DELETING holds, rising orphan counts, managed customer usage at 80%/100%, and backup age/drill failures. Compute customer totals from version reservations and physical totals using volume tools. Review audit record retention separately; no automatic audit purging was added.

Storage outage/full/permission errors prevent initial GENERATED publication, retain its idempotency identity and permit same-key recovery. Edits preserve the last published version. Missing/corrupt existing blobs return 404 and integrity alerts. Synthetic storage-write failure was tested; real full-disk, power-loss and ACL exhaustion were not induced.

## 8. Backup and restore runbook

Proposed service targets, **not achieved SLA claims**: RPO 24 hours and RTO 4 hours for a single-node pilot. Select business-approved targets and backup retention before deployment.

Backup checkpoint:

1. Disable cleanup/backfill; quiesce new generation/edit writes or take coordinated DB/volume snapshots with a documented watermark. Include pending operation records and their `.stage`/`.ready` evidence; do not copy only currently referenced final files.
2. Take an authenticated consistent MySQL backup (transactional tables, schema/version evidence, binlog/GTID watermark if used). Capture invitations, version/audit tables and all related auth/guest/share/RSVP tables. For Flyway V005+, include invitation messages, the schedule version on each wedding and all `wedding_ceremonies` rows in the same checkpoint. Never log credentials.
3. Snapshot/copy the **entire** private asset root and any separate approved legacy root, preserving immutable objects, manifests, leases/tombstones, retained versions and generation evidence. With writes quiesced, tie both snapshots to the same checkpoint ID.
4. Record schema revision, root-prefix mapping, backup times, table counts, object sizes/checksums and verification results. Encrypt backups, restrict access and keep an independently recoverable copy. Store JWT/configuration keys separately in a secret manager; losing/changing signing keys affects token continuity.
5. Verify backup completion and sample integrity before resuming writes. Do not treat an uncoordinated live file copy and unrelated SQL dump as a consistent recovery point.

Restore in an isolated environment:

1. Provision a new private persistent root and a disposable MySQL database; prevent public traffic and cleanup.
2. Restore metadata and all associated asset/legacy roots from the same checkpoint. Keep stable keys/metadata/checksums unchanged. Configure original legacy prefix -> restored legacy root; never broadly permit arbitrary historic absolute paths.
3. Start the matching schema-compatible application with strict existing/absolute roots and cleanup/migration disabled. On V005+, verify an owned ceremony schedule matches the checkpoint, including the wedding schedule version and the ordered ceremony rows. Use controlled test secrets/configuration, not printed command-line production credentials.
4. Run bounded inventory repeatedly with DB cursors; investigate missing/corrupt/shared/ambiguous references. Inspect stage evidence and pending operation leases separately. Resume creation using its original idempotency key only after verifying state; do not mass-reset PROCESSING operations.
5. Validate authorized private PNG/PDF, mixed legacy/new, generic and personalized tokens, revoked/expired tokens, and cross-customer denial. Compare original checksums. Ensure the old volume is unavailable so fallback cannot conceal a broken restore.
6. Repair corruption by restoring an independently validated exact version/manifest from backup during an approved maintenance window; there is no overwrite API that bypasses immutability. If exact data is unavailable, use existing authorized regeneration to publish a new version; do not silently label missing data GENERATED.
7. Record recovery elapsed time, checkpoint age and discrepancies; approve traffic resumption. Keep destructive retention disabled until the recovered inventory is signed off.

**Executed drill:** `StorageRestoreTests` creates unique fixtures, checks that JDBC targets `127.0.0.1:13307/invite_task4_*` and that `@@datadir` matches the recorded disposable directory under `target`, creates a fresh restore schema, copies all 12 application tables at a quiesced repeatable-read checkpoint, checks row counts, copies the temporary volume, and moves its original fixture volume offline. A second full Spring application validates the restored schema and serves byte-identical managed and legacy PNG/PDF from the new root. Generic/guest downloads, existing JWT continuity, expired/revoked token rejection and cross-customer 404 were verified. First successful storage-suite drill took **3.84 seconds**, and the first full-suite drill took **4.32 seconds**, including fixture creation and secondary application startup. These tiny-fixture timings are not a production RTO/RPO measurement. Host disaster recovery, encrypted offsite backup, point-in-time/binlog restore and network filesystem failover remain NOT TESTED.

## 9. Additive migration, rollout and backout order

V012 adds nullable `invitations.png_key`/`pdf_key` plus indexes, a version lifecycle table with FK/index/check constraints, and a maintenance audit table. It does not copy files, rewrite paths, delete rows, enable cleanup or change authentication tables. It is an **apply-once manual migration**; no Flyway/Liquibase or automatic startup DDL was added.

Rehearsed on separate clean and legacy-upgrade schemas: baseline + V006–V012 succeeded, a legacy invitation's ID/status/paths remained intact, and Hibernate validation passed. This does not approve its execution against development/production.

Approved rollout order:

1. Review SQL, storage permissions, proposed quotas/retention and this runbook. Back up DB plus files and rehearse restore.
2. Approve/apply V012 during a controlled deployment; record its completion. Do not point the new binary at an unmigrated schema.
3. Deploy with original approved legacy mapping, new persistent root, strict profile, cleanup/backfill false. Verify old downloads, catalog/previews, creation/edit, sharing and guest/RSVP flows.
4. Run inventory and per-row migration dry runs. Review discrepancy counts/checkpoint; approve a small backfill batch separately.
5. Enable migration only in the controlled operator process, pass a ticket, migrate explicit IDs, verify downloads/checksums, then turn it off. Originals remain retained.
6. Observe at least the agreed grace period; review dry-run candidates and a restore drill before separately approving any explicit cleanup list.

Backout: disable writers/maintenance, preserve DB version rows and files, and run the last compatible reader. Backfilled legacy records retain their old paths, but **new key-only rows cannot be served by the pre-Task-4 binary**. Do not claim binary rollback alone is lossless: retain a compatible reader or approve/rehearse a reverse shadow-path backfill for those rows. Never drop V012 columns/tables or delete new objects as a rollback shortcut. Historical legacy file deletion needs its own migration/retention approval and is not implemented here.

## 10. Operator commands and verification evidence

Normal local application startup does not execute maintenance. The trusted OS/operator entry point is `com.invitemagic.storage.StorageOperations`, which starts a temporary loopback-only application context and closes it after one operation. After V012 exists in the target database, examples (review before use):

```powershell
# Resolve runtime classpath; this command does not migrate any database.
.\mvnw.cmd -q dependency:build-classpath '-Dmdep.includeScope=runtime' '-Dmdep.outputFile=target/storage-runtime-classpath.txt'
$storageCp = 'target/classes;' + (Get-Content target/storage-runtime-classpath.txt -Raw).Trim()
java -cp $storageCp com.invitemagic.storage.StorageOperations --storage.operation=inventory
java -cp $storageCp com.invitemagic.storage.StorageOperations --storage.operation=retention-dry-run
java -cp $storageCp com.invitemagic.storage.StorageOperations --storage.operation=migration-dry-run --storage.invitation=123
# Continue inventory using its returned --storage.after-invitation and --storage.after-version cursors.
```

Apply commands are documented for an **approved** operation only; they were NOT run on live data:

```powershell
java -cp $storageCp com.invitemagic.storage.StorageOperations --storage.operation=migrate --storage.invitation=123 --storage.approval=APPROVED_TICKET --app.assets.migration-enabled=true
java -cp $storageCp com.invitemagic.storage.StorageOperations --storage.operation=cleanup --storage.versions=<reviewed-version-UUID> --storage.approval=APPROVED_TICKET --app.assets.cleanup-enabled=true
```

For disposable MySQL setup, reuse the isolated native server instructions in `REMEDIATION_03_RELIABLE_GENERATION.md`. Never substitute the development database. `scripts/SetupGenerationTestDatabase.java --storage` verifies `@@datadir` against `target/task3-mysql-path.txt` under the workspace `target` before creating fresh random `invite_task4_clean_*`/`invite_task4_upgrade_*` schemas and applying SQL. The implementation used MySQL 8.4.11 on 13307, not the development server on 3306.

Executed verification commands/results:

| Verification | Actual result / evidence |
|---|---|
| Task 3 before implementation: `mvnw -B -Dtest=ReliableGenerationTests,GenerationRequestTests test` with explicit isolated datasource | PASS: 20 total, 19 passed, 1 OS symlink skip |
| `java --class-path <resolved CP> scripts/InventoryLegacyAssets.java` | PASS, SELECT-only, 17 valid PNG + 17 valid PDF; `target/task4-live-validated.log` |
| `java --class-path <resolved CP> scripts/SetupGenerationTestDatabase.java --storage` | PASS clean + legacy upgrade; `target/task4-final-schema-setup.log` |
| `mvnw -B -DskipTests compile` | PASS; `target/task4-compile.log`, `target/task4-compile-phase2.log` |
| Storage suite: `-Dtest=StorageRestoreTests,ManagedStorageTests,LocalAssetStoreTests test` | PASS: 20 total, 19 passed, 1 skip; `target/task4-storage-verification.log` |
| Full backend `mvnw -B <isolated datasource overrides> test` | PASS: 111 total, 109 passed, 2 OS symlink skips; `target/task4-full-regression.log` |
| Final full backend rerun after directory-flush/cleanup-metric changes | PASS: 111 total, 109 passed, 2 skips in 1:48; `target/task4-final-regression.log`; restore drill 4.60 seconds |
| Legacy-upgrade schema `-Dtest=StorageRestoreTests,InvitemagicApplicationTests test` | PASS: 2 tests, Hibernate validation and restore/root-relocation provenance assertion; `target/task4-upgrade-verification.log`; restore drill 5.31 seconds |
| Frontend `npm.cmd test` | PASS: 27 tests / 2 files; `target/task4-frontend-tests.log` |
| Frontend `npm.cmd run build` | PASS TypeScript + Vite; `target/task4-frontend-build.log`; no static backend bundle was republished |
| Live V012/backfill/cleanup, real disk-full/power-loss, offsite/PITR, cloud/shared-volume multi-node failover, browser end-to-end deployment | NOT RUN / NOT TESTED; no approval or infrastructure claim |

Backend invocations explicitly supplied `spring.datasource.url`, username/password for the **disposable** server. The final commands guarded the URL prefix before Maven execution. `AuthMigrationTests` ran only against that isolated server. All existing suites were included, with no test exclusions: auth (20), auth migration (1), filter (2), frontend Java routing (2), Task 3 generation (20), editing (13), management/repository/context (10), renderer/resource validation (5), storage (20), preview cache/rate/integration (11), catalog/validator/preview (7).

Failures found during development were corrected, not hidden: incomplete controller-constructor test wiring/checked test-lambda handling; a test initializer overriding suite-specific disposable roots (causing 19 focused download/scan failures); and the restore harness creating JDBC statements before selecting its destination catalog. Focused reruns and the complete suite subsequently passed. Mockito dynamic-agent warnings and Windows directory-force limitations do not establish failed assertions. Neither symlink skip is claimed as PASS; run those tests on a symlink-capable CI worker.

## 11. Added/modified files

New `src/main/java/com/invitemagic/storage/` files:

| Files | Purpose |
|---|---|
| `InvitationAssetStore`, `LocalAssetStore`, `AssetKey`, `AssetKind`, `AssetMetadata`, `AssetContent`, `StoredAssetPair` | Storage contract, local immutable/verified streams, opaque key and bounded content contracts |
| `AssetStorageProperties`, `AssetStorageConfiguration` | Validated limits, deployment root and apply policy |
| `AssetVersion`, `AssetVersionRepository`, `AssetCatalog`, `AssetPublication` | Reservation/checksum/lifecycle model, transactional publication and quota boundaries |
| `AssetReference`, `AssetDownload`, `PrivateAssetAccess`, `AuthorizedAssetDownloads`, `LegacyAssetResolver` | Detached authorized reads, stream response, backwards-compatible confined mapping |
| `StorageInvitationSnapshot`, `StorageMetadataReader`, `StorageInventory` | Bounded read-only operator classification and snapshots |
| `StorageMigration`, `StorageMigrationTransactions` | Resumable exact-copy migration and guarded/audited key backfill |
| `AssetRetentionTransactions`, `StorageRetention`, `AssetMaintenanceAudit`, `AssetMaintenanceAuditRepository`, `StorageOperations` | Fenced retention decisions, explicit locked maintenance, audit and operator entry point |

Modified application files:

- `invitation/Invitation.java`, `InvitationRepository.java`: nullable keys and efficient reference/inventory queries.
- `invitation/InvitationService.java`, `InvitationController.java`, `StoredInvitationFiles.java`: existing URL/DTO availability plus common storage downloads after ownership checks.
- `invitation/InvitationEditingService.java`: publish new managed versions, snapshot keys and retain legacy compatibility/previous versions.
- `invitation/generation/GenerationFiles.java`, `GenerationPublisher.java`, `GenerationTransactions.java`, `GenerationReconciliationReader.java`: configured durable root, out-of-transaction copy, keys at existing fenced publish boundary, source/version retention.
- `sharing/InvitationShareService.java`, `PublicInvitationController.java`, `guest/PublicGuestController.java`: resolve legacy/new assets consistently and authorize before streaming.
- `src/main/resources/application.properties`: development-compatible storage defaults and disabled maintenance gates.

New operational/resources: `application-storage-production.properties`, `db/manual/V012__invitation_asset_storage.sql`, `scripts/InventoryLegacyAssets.java`, this report. Modified `scripts/SetupGenerationTestDatabase.java`: opt-in disposable V012 setup while preserving Task 3 behavior.

Tests: new `storage/LocalAssetStoreTests.java`, `ManagedStorageTests.java`, `StorageRestoreTests.java`, and `TestAssets.java`. Updated `AuthTestInitializer`, `AuthenticationAuthorizationTests`, `InvitationEditingTests`, `InvitationManagementTests`, `ReliableGenerationTests`, `TemplateCatalogIntegrityTests`: valid binary fixtures, new constructor/storage-key assertions, isolated roots and FK-safe test teardown. No production RSVP, guest management, authentication, frontend source or renderer pipeline changes were made.

## 12. Remaining risks and required approvals

- Local storage remains a **single-node pilot**, not automatic HA. Host/disk loss requires a valid backup; a second replica with its own local disk cannot serve these keys. Shared roots require verified filesystem locking/durability; a future private object-store adapter must preserve the same authorization/integrity/lifecycle contract. None was provisioned.
- Backups/drills/alarms need operational owners. No offsite infrastructure, power-loss durability, production recovery time, or production load guarantee is established.
- Unknown versions, legacy files, staging copies and ambiguous preparation holds can grow indefinitely; explicit investigation and approved future adoption/cleanup are required. Quotas cover managed reservations, not total physical legacy/staging usage.
- Version locks and advisory filesystem locks protect cooperating application/maintenance processes. Direct DBA writes or hostile OS mutation can bypass those protocols; restrict access. Scan budgets are cooperative, not hard I/O timeouts.
- Schema reproducibility remains H05: V012 is manual/apply-once. Review an automated migration system separately; do not introduce live `ddl-auto=update`.
- Browser end-to-end deployed URL/range behavior and symlink-capable host tests remain verification work. Existing frontend tests/build and API integration suites passed.

**Next human step:** review V012 and the persistent-root/backup plan, then approve the controlled schema/deployment rehearsal. Separate explicit approval is needed before live DDL, per-row backfill, any cleanup-enable setting or existing invitation-file deletion. The implementation does not execute those steps automatically.
