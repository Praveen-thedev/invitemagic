# Task 11C · Coordinated Backup, Disaster Recovery and Data Integrity

## Baseline and acceptance scope

The primary checkout is `D:\Projects\invitemagic` on `fix/coordinated-disaster-recovery`. It is based on committed Task 11B `c6a5adcfd09e9c3777b88eb6b280bffd1e5a9357`, whose parent is accepted Task 11A `4189d0a9a75c8e83759a514d885f98df0acf90cc`. The original staged content and audit reports are preserved on `safety/pre-11c-primary` and in the verified private backup. The working tree contains the Task 11C changes for owner review. The migration bytes and billing application code match integrated main.

**IM-R03 is locally verified for a quiesced disposable database and local private storage.** Production remains No-Go pending the operational and external gates below. No production backup, production restore, provider-side mutation, upload or deployment was executed.

## Recovery inventory

The V010 contract expects 29 application tables plus `flyway_schema_history`. The scripts capture the complete application schema, check migration history and compare source and restored table inventories and row counts.

| Area | Durable database state |
| --- | --- |
| Identity and wedding data | `customers`, `user_accounts`, `wedding_events`, `wedding_ceremonies`, `templates`, `invitation_messages` |
| Invitations and generation | `invitations`, `invitation_generation_operations`, `invitation_asset_versions`, `asset_maintenance_audit` |
| Guests and RSVP | `invitation_guests`, `invitation_share_links`, `invitation_rsvp_settings`, `invitation_rsvps` |
| Studio and portraits | `invitation_studio_drafts`, `studio_couple_photos`, `invitation_personalizations` |
| Cinematic | `cinematic_render_jobs`, `cinematic_render_snapshots`, `cinematic_video_admission`, `cinematic_video_assets` |
| Microsites | `wedding_microsites`, `wedding_microsite_publications` |
| Billing | `billing_orders`, `billing_order_keys`, `billing_attempts`, `billing_grants`, `billing_webhook_inbox`, `billing_refund_observations` |

The managed root includes invitation objects and integrity metadata, generation `.stage` and `.ready` paths, private `couple-photos`, published `videos` and `video-attempts`. Legacy storage is a separate root and its original-path prefix remains a deployment mapping. The backup copies both roots, so in-flight traces and irreversible publication evidence survive as well as active assets. FFmpeg processes, heap caches, preview buffers and frontend build trees are reproducible or transient. The matching JAR preserves shipped design assets, fonts, music and their licenses. Configuration, provider access and signing keys remain in the approved secret store.

The read-only window fences Spring HTTP writers and scheduled work such as video processing, generation startup recovery, refund/checkout reconciliation, photo purge and retention. Existing write and lease boundaries were retained. The tool verifies the recorded writer PIDs, the source server UUID and data directory, MySQL `super_read_only`, inactive replication appliers, the entire V010 table inventory, consistent schema history and a second read of each stored media hash. Retaining database rows alone would omit pending filesystem publication evidence.

## Tooling and safety

- `scripts/recovery/recovery.mjs` provides backup and restore plans, capture, verification and restoration. It streams the MySQL logical dump and media, bounds SQL and total operation time and payload bytes, rejects unsafe path components and overlapping roots, uses a private staging directory and an exclusive backup lock, and publishes only after integrity verification. The source must already be stopped and fenced by the deployment operator.
- The verifier requires an independent manifest SHA-256 receipt, release revision, JAR digest and exact Flyway checksums. It checks every object name, byte count and digest, and detects omitted, altered or extra files. The protected receipt is an authenticity dependency. An unauthenticated manifest is insufficient.
- Restore requires a fresh instance on a high loopback port, its own server UUID and actual data directory, an exact disposable marker, a generated recovery schema and empty isolated media roots. It refuses instances with any existing application schema. A failed restore leaves an incomplete marker and forensic evidence. A successful one preserves the SQL and media identifiers and verifies schema history and row counts. A compatible executable still needs Flyway validation and application smoke tests before a cutover.
- `scripts/recovery/recovery.test.mjs` includes verifier and destination negative tests. The reusable Windows scripts and synthetic fixtures under `scripts/recovery/fixture/` keep DB ports, temporary data and test-only credentials confined to the drill. The interruption script terminates only its own child processes and uses a new disposable database for each restore attempt.
- The [backup and restore runbook](../INVITEMAGIC_BACKUP_RESTORE_RUNBOOK.md) defines the separate maintenance fence, exact operator commands, encrypted off-site handling, retention, key recovery, alerting, cutover and rollback.

The manifest includes the UUID, checkpoint UTC and completion time, full baseline revision and matching JAR digest, MySQL version and collation, V001–V010 checksums, table counts, storage root roles, relative object keys, byte lengths and SHA-256. A synthetic inventory entry has the shape `{"key":"managed/videos/<synthetic-uuid>.mp4","bytes":3189332,"sha256":"<64-hex-digest>"}`. Credential values, customer names and raw RSVP/share tokens are excluded from receipts and logs.

## Actual restoration

The first drill used two independently initialized MySQL 8.4 instances, restored a paid personalized fixture with original media paths offline, passed Flyway validation, and verified identical PNG, PDF and MP4 downloads, private portrait ownership, the active microsite and guest RSVP, and paid and pending orders. Replaying Studio finalization reused the original invitation and video. The second drill checkpointed one completed video, one running lease and one queued job. After restore, both unfinished jobs completed exactly once under their original job IDs and replaying their submissions returned those IDs. The reusable fixture repeated the test with a generated portrait, a grandfathered invitation, a signed fake-gateway inbox event, a synthetic refund observation and restored denial of a previously revoked publication revision.

| Measurement | First drill | Interrupted-job drill | Reusable fixture before consolidation |
| --- | ---: | ---: | ---: |
| Verified backup bytes | 80,131,464 | 80,136,829 | 79,362,757 |
| Backup capture and source integrity checks before final bundle verification | 997 ms | 1,202 ms | 854 ms |
| Restore tool execution | 1,943 ms | 2,239 ms | 1,973 ms |
| Checkpoint age before import | 8,014 ms | 9,502 ms | 7,518 ms |
| Restore start to application readiness | 40,620 ms | 33,756 ms | 33,434 ms |
| Restore start through application validation | 52,328 ms | 106,144 ms | 106,246 ms |

The completed invitation retained the exact source PNG/PDF/MP4 bytes. FFmpeg decoded the recovered PNG and MP4, FFprobe verified 1080×1920 H.264, and PDFBox rasterized the recovered PDF. The application replay checks maintained ownership and a single purchase and invitation generation outcome. Checkout was paused, the provider adapter was disabled, and no live or merchant test provider call was made. These timings describe small local drills. Production-sized recovery, peak disk and monitoring alerts remain unmeasured.

The earlier reusable fixture recorded 18 payload objects. The full manifest and synthetic credentials are private local drill evidence and are excluded from the change set.

The consolidated Windows run used Temurin 25.0.4.1, Node 24.19.0, MySQL 8.4.11 and FFmpeg/FFprobe 9.1 on a Windows host with 16 logical processors and 31.3 GiB physical memory. The tested JAR is 74,557,267 bytes with SHA-256 `145dea9099b7cc88a3ce80d64016c83e01463e9981cf10e0155d93f4ee4eac95`. Storage was local. The Maven and browser suites shared the host during recovery, so these times include local contention.

The final consolidated rehearsal restored 79,362,763 bytes. Backup took 2,182 ms including final integrity verification and publication. Restore took 2,188 ms and the checkpoint was 9,241 ms old at import. From the start of restoration, readiness took 34,271 ms, application and media checks finished at 103,892 ms, and payment replay finished at 133,719 ms. The synthetic interval from stopping the original application writer to restored readiness was 49,494 ms. The restored H.264 MP4 was 1080 × 1920, 18.5 seconds and 3,044,870 bytes. The PNG, PDF and MP4 SHA-256 digests matched the originals, and PDFBox rasterized the recovered PDF. [Timing receipt](../../target/release-11c/integrated-source/target/restore-drill/recovery-fb98b31488ed40ccbcf832c7af323023/timing.json) · [PNG](../../target/release-11c/integrated-source/target/restore-drill/recovery-fb98b31488ed40ccbcf832c7af323023/royal.png) · [PDF](../../target/release-11c/integrated-source/target/restore-drill/recovery-fb98b31488ed40ccbcf832c7af323023/royal.pdf) · [MP4](../../target/release-11c/integrated-source/target/restore-drill/recovery-fb98b31488ed40ccbcf832c7af323023/royal.mp4)

Against the verified restored target, two reconciliation passes used in-memory provider evidence for the formerly pending order. Both passes preserved one settled attempt and exactly the purchased grants, and the fake gateway recorded zero create calls. The existing paid project remained usable during the checkout pause and finalization replay retained the original invitation and video identifiers. The first invocation exposed Spring DevTools restart on the test classpath. A second run passed the payment assertions, and the redirected Windows process returned an empty exit code. The final fixture disables restart, retains the process handle to obtain its exit code and logs stdout and stderr separately. [Restored payment replay](../../target/release-11c/integrated-source/target/restore-drill/recovery-fb98b31488ed40ccbcf832c7af323023/payment-reconciliation.log)

## Changed files

| Path | Purpose |
| --- | --- |
| `scripts/recovery/recovery.mjs` | Shared implementation for backup planning, capture, verification and guarded restore. |
| `scripts/recovery/recovery.test.mjs` | Backup inventory, integrity, compatibility and destination guard tests. |
| `scripts/recovery/fixture/seed.ps1`, `seed.mjs` | Isolated source instance and synthetic cross-feature checkpoint. |
| `scripts/recovery/fixture/rehearse.ps1`, `verify-restored.mjs`, `validate-restored.java`, `ReadSamplePdfs.java` | Offline original, disposable restore, Flyway and application assertions, FFmpeg and PDF verification. |
| `scripts/recovery/fixture/ReconcileRestoredPayment.java` | Fake-provider capture and replay on the recovered synthetic order. |
| `scripts/recovery/fixture/interrupt.ps1` | Documented refusal and interruption checks followed by a fresh-target retry. |
| `docs/INVITEMAGIC_BACKUP_RESTORE_RUNBOOK.md`, `docs/audit/09_REMEDIATION_BACKLOG.md` | Operations and verified remediation status. |
| `docs/audit/11C_DISASTER_RECOVERY_REPORT.md`, `docs/audit/GIT_BRANCH_CONSOLIDATION_REPORT.md`, `docs/audit/INVITEMAGIC_TASK_11C_DISASTER_RECOVERY.md` | Evidence, Git records and the supplied recovery brief. |

## Regression and negative testing

| Verification | Result |
| --- | --- |
| Maven | `mvnw.cmd -o -B -ntp -DfailIfNoTests=true -Dvideo.requireEncoder=true verify` ran on MySQL 8.4.11 in the isolated build. It reported 194 passed, zero failed and three skipped in 11 min 14 sec. The opt-in collection benchmark and two Windows-native symlink tests were skipped. Native FFmpeg rendered both English and Hindi MP4 fixtures. Storage, authentication, ownership, billing, payment concurrency and delivery recovery regressions ran. |
| Migration | Fresh V001–V010 and Flyway validate passed on disposable MySQL. A separate run started at V009, inserted a grandfathered invitation, applied exactly V010, validated ten checksums and confirmed a second migration applied zero changes. The invitation kept its identifiers, unbilled policy and original card references. All ten packaged migration files match the integrated baseline byte for byte. |
| Frontend | Locked offline `npm ci`, ESLint, TypeScript/Vite and 49 Vitest tests passed. Fresh Vite output matched the three checked-in static entry files after line-ending normalization. Packaged entries matched the checked-in bytes exactly. Windows PowerShell stopped the first build wrapper on Vite warning output. The `cmd.exe` retry completed with exit 0 and retained the existing runtime-font and size warnings. |
| Browser and ingress | Four Vite, eleven packaged Spring and six real Windows Nginx Playwright scenarios passed, including simulated checkout, localization, private and public media, revocation, and security routes. Five scenarios designed for edge checkout or ingress were skipped in the direct Spring run and exercised in the real Nginx run. |
| Recovery scenarios | Five Node tests passed and one native symlink test skipped. Source writer and writable database preflights, wrong destinations, repeated restoration, SHA-256 corruption, missing members, incomplete bundles, wrong Flyway checksums and inadequate budget were exercised. |
| Forced interruption and retry | An actual free-space preflight refusal preceded a deliberately terminated backup. The partial set stayed unpublished and the stale lock blocked the next plan. After explicit lock release a retry published a verified bundle. A separate process was terminated during restore media transfer. It left an incomplete marker, target reuse was refused, and the same bundle restored to a newly initialized MySQL target in 3,347 ms. |
| Native fixture limit | The file-symlink verifier case remains skipped on this Windows host. The interruption test exercised the media phase of restore. A forced kill inside the SQL import phase, Linux containers and the production recovery environment remain unverified. |

Run the Windows drill from an isolated copy of the primary source under `D:\Projects\invitemagic\target\release-11c`. Copy tracked source plus the Task 11C scripts, and exclude local Spring overrides, `.env`, databases and private media. Confirm Java 25, Node 24, MySQL 8.4, FFmpeg and FFprobe are available and the fixture ports are free. The first command packages classes and builds the fixture classpath without cleaning the source.

```powershell
.\mvnw.cmd -o -B -ntp -DskipTests package dependency:build-classpath '-Dmdep.outputFile=target/release-classpath.txt'
node --test scripts/recovery/recovery.test.mjs
New-Item -ItemType Directory -Force target/restore-drill | Out-Null
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/recovery/fixture/seed.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/recovery/fixture/rehearse.ps1 -Revision c6a5adcfd09e9c3777b88eb6b280bffd1e5a9357
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/recovery/fixture/interrupt.ps1
```

[Maven log](../../target/release-11c/integrated-source/target/task11c-integrated.log) · [Recovery unit tests](../../target/release-11c/integrated-source/target/recovery-unit.log) · [Vite Playwright](../../target/release-11c/integrated-source/target/legacy-browser/playwright-vite-latest.log) · [Spring Playwright](../../target/release-11c/integrated-source/target/legacy-browser/playwright-spring-latest.log) · [Nginx Playwright](../../target/release-11c/integrated-source/target/edge-browser/runner.log) · [Offline restore and job recovery](../../target/release-11c/integrated-source/target/restore-drill/final-rehearse.log) · [Interruption and retry](../../target/release-11c/integrated-source/target/restore-drill/interrupt.log) · [Exact V009 to V010 upgrade](../../target/release-11c/integrated-source/target/v009-upgrade.log) · [Frontend and packaged migration parity](../../target/release-11c/integrated-source/target/final-parity.log)

## Release gates and rollback

Linux container and symlink validation, deployed HTTPS ingress, an approved Razorpay merchant test and reconciliation drill, encrypted off-site transport, key recovery, retention, alerting and production-sized recovery remain release gates. Docker CLI and WSL were unavailable. Local Windows Nginx exercised HTTP ingress. Merchant reconciliation after a checkpoint requires authoritative provider evidence under separate approval. The local drill did not measure production filesystem high-water use or the customer-facing write pause. Deployments with an adopted Flyway `BASELINE` entry need independent recovery verification because this tool requires ten successful SQL entries.

Keep traffic and billing mutations paused until data, assets, access boundaries, post-checkpoint writes and external payments have been independently reconciled. Roll back an isolated failed trial by keeping it quarantined and selecting a new disposable target or the last independently verified backup. An operational cutover reversal requires a verified compatible artifact, the original authoritative checkpoint or restored pair, and reconciliation of writes since the switch. No historical migration is rewritten or rolled back by the tooling.

The [Git consolidation report](GIT_BRANCH_CONSOLIDATION_REPORT.md) records the verified backup, local preservation commits, current IntelliJ checkout and pending Task 11C commit review.
