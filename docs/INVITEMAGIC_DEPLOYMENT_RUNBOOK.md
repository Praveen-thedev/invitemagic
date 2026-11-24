# InviteMagic deployment and recovery runbook

InviteMagic ships a Java 25 Spring Boot 4.1.2 backend and a React/Vite frontend. MySQL 8.4 is the database. The local asset adapter is supported on one application instance with durable external storage. GitHub Actions verifies code and builds smoke images on disposable runners. Release approval, schema changes and deployment are manual.

## Preflight and approvals

1. Record the approved PR, green hosted Java/MySQL/Flyway/container, frontend and dependency checks, release tag, commit SHA, jar checksum and image digests. Review any dependency advisories and confirm that release-blocking findings are resolved or covered by an explicit, time-bound risk decision.
2. Confirm the exact target MySQL host, port, server UUID, database and account. Inspect the live Flyway history, compare schema structure to the canonical schema for the expected version, and check charset/collation, grants and non-table objects. Stop on identity, checksum, history or structure differences. Previous reports are historical observations. [Flyway adoption and structural preflight](FLYWAY_ADOPTION_RUNBOOK.md)
3. Quiesce writes, schedulers and in-flight generation. Capture one recoverable checkpoint for MySQL, including Flyway history and generation operations, and **all** asset roots, including managed, legacy, staging and ready evidence. Record the checkpoint coordinate, root mappings, archive checksums, restore order and retention. Restore a copy on isolated infrastructure and verify it before touching the approved target. [Task 4 backup and restore procedure](REMEDIATION_04_STORAGE_RECOVERY.md)
4. Record the compatibility of the old and new application with the expected schema, key-only invitations, legacy paths, existing guest links and RSVP data. Choose a compatible recovery release or a coordinated database and asset restore plan. Confirm separately approved ownership and scope for migration, baseline, backfill or deletion. Keep both storage apply flags false during rollout.
5. Provision private storage mounts before application startup. The backend uses UID/GID `10001:10001`. The managed root must be readable, writable and traversable. It holds `invitations/`, immutable objects and checksums, and `.stage` and `.ready` generation directories. Make the legacy root readable and traversable and mount it read-only wherever possible. Record the historical original path prefix separately from the current legacy mount. Reject unsafe links in roots and keep the mounts outside the frontend document root. Monitor filesystem usable bytes, quota, inode availability and I/O errors.

## Fresh environment

1. Provision a confirmed empty MySQL schema with InnoDB, `utf8mb4` and `utf8mb4_unicode_ci`. Use a scoped, separately authorized migration identity and the exact migration files from the release.
2. Complete a one-off Flyway 12.4.0 `info`, `migrate`, `validate` and repeated no-op `migrate` sequence using the adoption runbook settings. Confirm four successful SQL rows, V001 through V004, with checksums in `flyway_schema_history`. Record the resulting version and compare structure. Apply separately reviewed template reference data for renderable catalogue entries. [Fresh-schema commands](FLYWAY_ADOPTION_RUNBOOK.md#fresh-installation--only-a-confirmed-empty-schema)
3. Proceed to controlled startup after schema approval.

## Existing environment

1. Rehearse release-specific steps on the isolated restored copy. For an already tracked database, validate history and rehearse pending migrations in order. For an untracked database, the verified V011-equivalent structure uses explicit baseline version **1** then applies V002 through V004. The verified Task 4-compatible V012-equivalent structure uses explicit baseline version **2** then applies V003 and V004. A tracked V003 database applies V004 through its existing history. Approve exactly one adoption path after structural comparison. Record the successful baseline marker and any later SQL rows. [Existing-schema commands and history checks](FLYWAY_ADOPTION_RUNBOOK.md#existing-deployment--explicit-adoption-after-approval)
2. Reconfirm the target identity and recovery checkpoint before approved writes. Run the one-off migration sequence with application writers quiesced. Validate history, schema structure and key relationships. Do not rerun the historical manual V012 or enable implicit baseline.
3. Proceed to controlled startup only after sign-off on the migration outcome.

## Build and controlled startup

Use Java 25, the committed Maven wrapper, npm and Docker with BuildKit. Build the backend image from the jar that passed `verify` on the same commit. Run these image-build commands from the repository root after the guarded suite has produced `target/invitemagic-0.0.1-SNAPSHOT.jar`.

```sh
docker build --tag invitemagic-backend:reviewed .
docker build --tag invitemagic-frontend:reviewed frontend
```

The Linux local smoke command is `bash scripts/ci/backend.sh` from a clean checkout with Docker, Java 25, Bash, curl and OpenSSL. It runs Maven verify, builds both images and starts them on a new private Docker network with fresh MySQL and temporary asset mounts. It removes the fixture containers, network and temporary storage at exit. It does not load deployment environment files. Use the Docker images in a release only after reviewing hosted results and recording provenance.

For deployment, inject approved runtime secrets and the exact verified JDBC URL using the names in `.env.example`. Use a least-privilege app account with application DML and appropriate schema reads. Mount persistent managed and legacy storage externally and use a read-only container root with a writable `/tmp`. Start one backend using the `storage-production` profile. Keep Flyway disabled at runtime. Hibernate `validate` must succeed. Allow at least 45 seconds for a container stop and check that traffic is drained before shutdown. The profile configures a 30-second Spring shutdown phase timeout. Operation recovery still relies on Task 3/4 fencing, leases and reconciliation.

Use a private Docker network and give the backend the `backend` alias on port 8080. The frontend serves HTTP on 8080 and proxies `/api/` on the same origin. Publish only the frontend through the approved ingress. Configure TLS, trusted scheme forwarding and origin handling at that ingress and verify browser POSTs against the final HTTPS origin before cutover. Preserve the public Host and treat forwarded headers as untrusted unless the selected runtime/edge explicitly sanitizes them. Rate limit at the edge using the actual client address. The backend deliberately does not derive client identity from untrusted forwarded IP headers. Avoid access logs that include complete share/guest URLs or authorization headers.

Use `docker exec <backend-container> invitemagic-health liveness` and `docker exec <backend-container> invitemagic-health readiness` from the private runtime. Liveness measures application availability state. Readiness additionally checks MySQL connectivity and managed/legacy root accessibility and the generation free-space threshold. The probes expose status only through the container-local `127.0.0.1:8081` listener. Do not publish the management port or proxy to it. Readiness is a read-only check and does not exercise real writes, detect all quota/I/O failures, or verify Flyway history after startup. Monitor actual write failures and storage capacity separately.

Before routing traffic, check startup logs for schema validation and verify a synthetic account with private image/PDF downloads, cross-customer denial, a legacy image/PDF from the approved rehearsal dataset, new managed assets and integrity manifests, generic and guest share URLs, revoked and expired denial, regeneration and RSVP. Verify browser route refresh and both authenticated and public API requests through the approved TLS edge. Record the app revision, migration version, asset-root mapping, free bytes and alerts. Keep the application at one serving node with local assets. Additional nodes require a separately validated shared or object-storage design.

## Rollback and restore

- Stop traffic and writers on readiness, schema, permission, asset or authorization failure. Preserve logs, history, immutable files, generation operation records, and `.stage` and `.ready` evidence. Keep cleanup and backfill apply disabled.
- Prefer reversible configuration corrections or an approved forward fix. MySQL DDL can commit partially. Replacing the image leaves the schema in place. Never drop the storage tables or erase history to force rollback.
- A pre-Task-4 binary cannot read new storage-key-only invitation rows. Use a compatible reader, a separately approved data plan, or a matched database and asset checkpoint. Obtain approval for the data loss or reconciliation implications of restoring a checkpoint.
- Restore onto isolated private roots first, with original fixture roots offline. Confirm server identity and Flyway history, compare schema, verify manifest digests and representative PNG/PDF bytes, validate asset keys and legacy mapping, and test ownership, generic and guest shares, revoked and expired links, and RSVP. Verify pending generation recovery and inventory dry-run without enabling deletion. Record the tested recovery duration and data-loss point before authorizing cutover. [Storage recovery and integrity checks](REMEDIATION_04_STORAGE_RECOVERY.md)

## Repository controls and dependency triage

Require the three hosted checks and human review on `main`. Enable secret scanning and push protection where the repository plan supports them. Keep workflow edits, image pins and migration changes under review. No repository settings are implied by the workflow files.

OSV scans the Maven manifest and both npm lockfiles on PRs and on `main`. The PR check blocks newly affected package-version/advisory pairs of any severity and lists inherited pairs separately. The `main` check exposes unresolved findings by failing. Assign an owner and remediation deadline for inherited findings. Triage high/critical and unscored findings before release by checking affected versions, dependency reachability and available fixes. Any exception requires documented expiry, compensating measures and explicit approval. Scanner failure or incomplete ecosystem coverage requires investigation before release approval. Keep image OS/CVE review as a separate release check.
