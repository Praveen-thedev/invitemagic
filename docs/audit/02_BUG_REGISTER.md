# Confirmed defect register

Baseline is `refactor/production-hardening` at `583585e` on December 12, 2026. Payment branch observations are identified separately. Reproduction uses synthetic data and non-production fixtures. Line numbers refer to the baseline.

## IM-A01 · P1 · Shared proxy request quota

- **Evidence and root cause.** The supplied Nginx configuration proxies requests on one backend connection boundary, and the Java limiter keys requests by the servlet peer address. This is a deterministic topology issue when traffic uses only that proxy address. The preview limiter has the same dependency on the peer address. The direct-mode spoofing test already demonstrates that arbitrary forwarded headers do not establish a different client. [Nginx proxy](../../frontend/nginx.conf#L15) · [Auth limiter](../../src/main/java/com/invitemagic/auth/AuthRequestFilter.java#L98) · [Preview limiter](../../src/main/java/com/invitemagic/template/PreviewRateLimiter.java#L25)
- **Safe reproduction.** In a disposable ingress fixture, use separate synthetic clients in a small controlled request series and corroborate the peer seen by Spring. The present request budgets are shared over a single unsanitized proxy connection boundary. Source and connection topology establish the mismatch. An actual container ingress run is pending.
- **Expected / actual.** Independent customers should have independent rate budgets behind the supported edge. With the supplied proxy topology alone, unrelated customers consume the same budget.
- **Impact / fix / effort.** Registration, login, upload, RSVP and previews can throttle legitimate peak traffic. Configure an explicitly trusted proxy boundary, retain global admission caps, strip untrusted forwarding, and regression-test independent clients, spoofing rejection and overload. Two to four days. Owner approval required.

## IM-A02 · P2 · Upload size mismatch behind Nginx

- **Evidence and root cause.** The photo decoder accepts a bounded 10,485,760-byte body by default, and the frontend advertises 10 MiB. The supplied Nginx server rejects request bodies above 3 MiB. [Proxy limit](../../frontend/nginx.conf#L6) · [Photo codec](../../src/main/java/com/invitemagic/personalization/CouplePhotoCodec.java#L26) · [Nginx directive](https://nginx.org/en/docs/http/ngx_http_core_module.html#client_max_body_size)
- **Safe reproduction.** Submit a valid synthetic four-MiB JPEG or PNG through container ingress to an authorized draft, then compare with direct Spring. Nginx's documented directive resolves the expected HTTP 413 before Spring receives it. Container reproduction is pending.
- **Expected / actual.** The supported workflow accepts valid, authorized photos under the advertised limits. The proxy rejects a subset before decoding.
- **Impact / fix / effort.** Valid customer uploads fail despite meeting UI limits. Align only the photo route, test both sides of 3 and 10 MiB, keep the predecode and other route limits, and exercise disk buffering with concurrency. One to two days. Edge approval and container verification required.

## IM-A03 · P2 · Legacy thumbnail performs two active catalog lookups

- **Evidence and root cause.** `collectionThumbnail` checks the active template then delegates to the full preview method for families without bundled thumbnails. That method rechecks the same template. The active-template reader calls the repository. A fresh baseline unit probe failed with two observed calls instead of one. [Thumbnail call sites](../../src/main/java/com/invitemagic/template/TemplatePreviewService.java#L45) · [Repository delegation](../../src/main/java/com/invitemagic/template/TemplateCatalogReader.java#L24) · [Baseline failing assertion](../../target/audit-restart/thumbnail-before.log)
- **Reproduction.** Call `collectionThumbnail("ROYAL_GOLD", EN)` with the normal catalog method spied or mocked. It is the same fallback as `GET /api/v1/templates/ROYAL_GOLD/preview?size=thumbnail`.
- **Expected / actual.** Every request should validate the current active row once. The baseline performs two validations per successful fallback, including warm cache hits.
- **Impact / fix / effort.** Avoidable SQL and transaction acquisition under browsing load. Move the existing bounded render path into one shared helper and reuse the resolved catalog code. Retain one authorization check per request, the original cache key, render limits, bytes and error semantics. Half a day. Approved low-risk change. Add an assertion for lookup counts, cache reuse and rejection after deactivation.

## IM-A04 · P3 · Startup comment points to a historical manual migration

- **Evidence and reproduction.** Read the generation comment in shared configuration alongside Flyway's configured classpath and the actual chain. The comment names V011, which exists in the legacy manual archive for generation operations. The active canonical V001 already includes those operations. [Configuration comment](../../src/main/resources/application.properties#L67) · [Canonical migration](../../src/main/resources/db/migration/V001__canonical_pre_storage_schema.sql#L129)
- **Expected / actual.** Operator guidance should point at the verified release migration chain. The comment points to the separate legacy numbering.
- **Impact / fix / effort.** A developer can look for or apply the wrong script. Correct the comment, leave runtime properties intact and verify repository diff and build. Under an hour.

## IM-A05 · P2 · Share history materializes all links before filtering

- **Evidence and root cause.** The owner listing calls a repository method with no limit or `guestId` restriction. It loads all invitation links and filters out guest links in Java. The issuance cap counts currently active links and does not bound history. A disposable SQL comparison showed an owner-scoped filesort in both baseline and proposed smaller result shapes. [Owner list](../../src/main/java/com/invitemagic/sharing/InvitationShareService.java#L59) · [Repository](../../src/main/java/com/invitemagic/sharing/InvitationShareLinkRepository.java#L11) · [Plans](../../target/audit-restart/explain-shares.log)
- **Safe reproduction.** In a disposable fixture, seed an owned invitation with generic and guest links including expired/revoked rows. Call its authorized history endpoint and inspect the repository result count. The repository returns every row for that invitation while the API returns only generic metadata. Historical generic rows continue growing with issuances over time.
- **Expected / actual.** The generic history workflow should fetch generic metadata in bounded pages. The current path hydrates unrelated guest entities and returns unbounded generic history.
- **Impact / fix / effort.** Large guest lists and long-lived invitations can increase database work, heap and response size. Move filtering and projection into SQL and add compatible cursor pagination after contract review. One to two days. Regression cases must cover owner isolation, guest exclusion, page boundaries, revoke and access to historical links. No deletion is needed.

## Suspected issues for measurement

| ID | Priority | Hypothesis and next evidence |
| --- | --- | --- |
| IM-S01 | P2 | Cold preview follower failures may be material under host contention. The timeout behavior is deterministic when the owner exceeds the one-second wait, but production prevalence is unmeasured. Collect p95/p99, owner-versus-follower counts and DB/pool time under load. |
| IM-S02 | P2 | Studio list sorting may become expensive for heavy historical owners. The small MySQL plan filesorts over a one-row estimate. Seed realistic per-owner history and compare existing indexes before proposing DDL. |
| IM-S03 | P2 | Browser film blobs may strain memory on lower-end devices. Profile real mobile playback/download near the configured file cap before replacing bearer-authenticated blob delivery. |
| IM-S04 | P2 | Separate backend asset and database checkpoint timing may leave photo or billing recovery gaps. Run a fresh mixed-data restore with original mounts offline and explicitly compare paid orders, draft pins and immutable checksums. |
| IM-S05 | P2 | Frequent range playback may repeatedly verify full-file integrity and amplify I/O. Quantify bytes read per request during range-heavy playback before designing a safe inode/version-bound integrity cache. |

Release blockers, test gaps and external verification requirements are listed in the [readiness report](08_PRODUCTION_READINESS.md) and [remediation backlog](09_REMEDIATION_BACKLOG.md). No production exploit or funds loss was demonstrated.
