# Database audit

## Schema and migration boundaries

The release candidate contains V001–V009. V001 canonicalizes customer/account, event/template/invitation, share, guest, RSVP and generation tables. V002 adds immutable asset metadata and maintenance audit. V003 adds language; V004 captions; V005 ceremony rows; V006 job admission, snapshot, queue and completed asset; V007 Studio drafts; V008 website and immutable publication; V009 photo metadata and invitation personalization. Historical manual SQL is outside Flyway's classpath location. Reference template activation is installed separately. The playbook keeps runtime Hibernate on validate and Flyway disabled by default. No existing migration should be edited.

Payment branch V010 adds scope and six ledger tables. Order and request-key uniqueness, provider-scoped external IDs, attempt uniqueness and per-order grants defend idempotency. Amounts are stored as BIGINT paise and checked against the INR snapshot. Verified capture and grant insertion share a transaction. The refund observation table is cumulative financial evidence without a staff refund/dispute workflow. Only the reviewed payment revision may validate/apply V010; deploying the audit revision against tracked V010 with strict Flyway can trigger a future-migration validation failure.

## Read and write paths

- Preview's catalog lookup selects by unique template code and current availability. IM-A03 baseline had two active lookups on standard thumbnail fallback. Preserve activation validation on warm cache hits.
- Studio draft selection is owner scoped and revision checked. The listing paginates. V007 keys protect invitation attachment and submission replay. Video queue due, lease and owner/status indexes match bounded admission/worker paths.
- Published website key and active pointer use scoped constraints. Content snapshots retain stable references and approval history. Guest and RSVP use bounded scoped selects and uniqueness on link token and submission/guest keys.
- Invitation generation claims idempotent operations in separate transactions, renders outside the claim and publishes ready immutable files. A DB commit involving disk still needs reconciled evidence and a matched restore boundary. Video snapshots/leases use separate claim and publish. Payment uses DB reservation before provider requests. Confirm lock ordering and deadlock telemetry at load.
- Most owner collections paginate. No index should be added or removed using only samples from an almost-empty database. CSV and scheduling sizes, photo counts, build queues and JSON bounds are explicit. Data retention for financial, privacy and snapshot history remains a policy decision.
- Owner generic share history is an exception. It loads every link for the invitation, including guest rows filtered after hydration. A disposable EXPLAIN comparison selected the invitation index with filesort for both current and proposed paginated/projected shapes. Reduce the returned rows first; inspect indexing only with cardinality evidence. [Share-history plans](../../target/audit-restart/explain-shares.log)
- Invitation reads explicitly fetch event and template via entity graphs. Account lookups fetch the customer. That reduces obvious lazy-load loops in those paths. There is no general per-route query budget measurement across DTO mapping, preview authorization and phase polling. [Invitation repository](../../src/main/java/com/invitemagic/invitation/InvitationRepository.java#L19) · [Account repository](../../src/main/java/com/invitemagic/auth/UserAccountRepository.java#L8)

## Disposable baseline EXPLAIN evidence

| Query | Selected key | Result and limit of evidence |
| --- | --- | --- |
| Active catalog by code | `template_code` | Const lookup, one examined row estimated |
| Owner draft list with sort | `uk_studio_owner_key` | Uses filesort in the sample despite available owner/update index. Estimate one row. See IM-S02. |
| Due queued video | `ix_video_due` | Ref range prefix and covered ID lookup in sample |
| Photo tombstone purge | `ix_couple_photo_purge` | Index access in the sample. Need retained-photo volume before tuning. |

These SQL plans were repeated against the restart's disposable MySQL fixture after checking its loopback port, schema and data directory. They are plan evidence, not production scans, IO or latency. [EXPLAIN output](../../target/audit-restart/explain.log)

The restore suite copies explicit table subsets for immutable card metadata, selected microsite artifacts, authorization and a video transport fixture. The list excludes `studio_couple_photos`, `invitation_personalizations` and Studio draft state. Payment tables belong to a separate release. Stage a coordinated snapshot with those tables, private volumes, timestamp and consistent publication/attempt references before accepting RPO or RTO. [Restore fixture](../../src/test/java/com/invitemagic/storage/StorageRestoreTests.java#L198) · [Flyway runbook](../FLYWAY_ADOPTION_RUNBOOK.md)
