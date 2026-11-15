# Remediation 03 — Reliable initial invitation generation

Implementation and verification: 15–16 November 2026. Branch: `fix/reliable-invitation-generation`. Baseline HEAD: `d6fc4a8` (Tasks 1 and 2 merged). Working tree was clean, with no unmerged index entries, before implementation. No commits, pushes, branch changes, stash operations or development-database migrations were performed.

**Deployment prerequisite:** review and approve `V011__invitation_generation_operations.sql` before deploying/restarting this updated backend against development or production. The new entity requires its table under the existing `ddl-auto=validate`; an unmigrated database will fail validation. V011 was applied only to explicitly isolated test schemas on a separate native MySQL process, not `localhost:3306/invitemagic`.

## 1. Baseline diagnosis and inspected contracts

Read H03 in `docs/ARCHITECTURE_AUDIT.md`, the Task 1/2 conflict verification and preview-performance reports, and the attached Task 3 specification. Inspected:

- `invitation/InvitationService.java`, `InvitationController.java`, `Invitation.java`, `InvitationRepository.java`, `InvitationEditingService.java`, `StoredInvitationFiles.java`, and creation/detail/update DTOs.
- `event/WeddingEvent.java`, `WeddingEventRepository.java`, `customer/Customer.java`, `CustomerRepository.java`.
- `template/InvitationTemplate.java`, its repository, `TemplateService`, `TemplateCatalogReader`, preview services/configuration and startup validation.
- `rendering/InvitationRenderer.java`, `SvgTemplateRenderer.java`, `XmlTextEscaper.java`.
- `auth/CurrentCustomer.java`, security configuration/filter/exception handling, sharing generated-state checks, RSVP/guest relationships and their regression tests. `InvitationRsvp.java` was inspected and not changed.
- Base SQL, manual V006–V010, application properties, Maven dependencies and all relevant test/fixture conventions.
- `frontend/src/api/client.ts`, typed contracts, invitation form/detail pages, frontend tests and static publishing scripts.

Original creation contract: authenticated `POST /api/v1/invitations`, existing `CreateInvitationRequest` fields (`phoneNumber`, `customerName`, `brideName`, `groomName`, `weddingDate`, `venue`, `city`, `templateCode`), response `201` with `invitationId`, `status`, `pngUrl`, `pdfUrl`. Claimed customer fields did not establish ownership. Downloads remain `/api/v1/invitations/{id}/image` and `/pdf`.

Previously creation inserted an event and PROCESSING invitation, wrote PNG/PDF directly under uploads, and set GENERATED inside one transaction spanning rendering. There was no durable retry identity or file/commit reconciliation. Editing already used immutable staging and snapshot checks; its production implementation was left unchanged.

## 2. Before / after sequence

```mermaid
sequenceDiagram
  participant C as Customer
  participant S as Original creation service
  participant D as MySQL
  participant R as Renderer / uploads
  C->>S: POST invitation
  S->>D: Begin; insert event and invitation
  S->>R: Write PNG then PDF while transaction stays open
  S->>D: Set file pointers, GENERATED; commit
  S-->>C: 201
  Note over S,R: Failure can leave orphan/partial files; retry creates another identity
```

```mermaid
sequenceDiagram
  participant C as Customer
  participant O as Generation orchestrator
  participant A as Transaction collaborators
  participant D as MySQL
  participant F as Private stage / immutable ready files
  C->>O: POST with customer-scoped Idempotency-Key
  O->>A: Read durable operation and compare fingerprint
  alt Complete or still leased
    A-->>O: Existing invitation identity
    O-->>C: Same generated result or 202 PROCESSING
  else New or recoverable operation
    O->>O: Validate active/renderable template; acquire bounded capacity
    O->>A: Transaction A: reserve or claim
    A->>D: Commit event/invitation once, claim token and lease
    O->>F: Render and validate pair outside transaction
    Note over A,D: Short lease-renewal transactions on a separate bounded scheduler
    O->>F: Move private stage to unique ready directory
    O->>A: Transaction B: lock, fence, verify owner and state
    A->>D: Publish both pointers + GENERATED atomically; commit
    O-->>C: 201 with stable identity and existing URL fields
  end
  Note over O,D: Uncertain publication: re-read durable state; retain assets on every uncertain outcome
```

## 3. Idempotency, fingerprint and state model

The additive `invitation_generation_operations` table stores customer ID, SHA-256 key hash, SHA-256 canonical request fingerprint, unique invitation reference, state, server-generated attempt UUID, attempt count, lease/retry deadlines, timestamps and sanitized failure category. It does not store raw keys, raw request JSON, passwords, JWTs or extra customer contacts.

Database constraints include **UNIQUE(customer_id, key_hash)** and unique invitation ID, customer/invitation foreign keys, state/attempt checks, and `(state, lease_until, id)` recovery index. The dedicated table scopes keys to creation, independently of RSVP idempotency. Uniqueness is enforced by MySQL, not a Java map. A losing reservation transaction rolls back its inserted event/invitation. Reservation uniqueness/lock races get bounded retries, then a sanitized retryable response.

Canonical fields are bride, groom, wedding date, venue, optional city and template code. Strings are stripped at their boundaries and normalized to Unicode NFC; blank city becomes null. Length-prefixed UTF-8 values and ISO date text produce an unambiguous fingerprint. Ignored `phoneNumber`/`customerName` do not affect ownership or fingerprint, but still obey the existing DTO validation when supplied. Owner identity comes exclusively from `CurrentCustomer`.

| Durable state | Replay / transition |
|---|---|
| No row | Validate request/template, reserve event/invitation and operation, enter PROCESSING with attempt 1 |
| PROCESSING, valid lease | Return 202 with same ID, no competing render |
| GENERATED | Same key/body returns existing ID and stable URLs, no event creation or render; template deactivation does not invalidate an already generated historical invitation |
| FAILED | After configured backoff, claim another attempt against the same event/invitation; new token fences the previous attempt |
| PROCESSING, expired lease | Client retry can claim a new token against the same identity; validate/reuse the previous ready pair if available, otherwise render anew |
| Retry limit reached | Persist FAILED and return 409 requiring support; do not create another identity automatically |
| Any state, different fingerprint | 409 without changing existing work |

Defaults: 300-second lease, renewal every lease/3 seconds, three attempts, backoff of 5 × failed attempt seconds (bounded at 300), two simultaneously admitted initial generations per JVM. Timestamps are truncated to MySQL DATETIME(6) precision before persistence to avoid rounding a zero-backoff deadline into the future.

The local active-operation set only prevents same-process takeover of a renderer still running after lease expiry; it is bounded by render admission. Database uniqueness, row locks and tokens remain the durable correctness mechanism. Across process pauses/partitions an expired lease can allow overlapping physical computations, but a stale token cannot publish. This is fenced publication, not a distributed exactly-once CPU/filesystem guarantee. Clocks must be synchronized when deploying multiple instances.

## 4. Transaction boundaries

`InvitationGenerationService.create` is a Spring-proxied `NOT_SUPPORTED` orchestrator. `GenerationTransactions` methods are separately proxied `REQUIRES_NEW` collaborators; there is no reliance on self-invoked transactional methods.

- **Read:** short read-only operation lookup and fingerprint comparison. Completed replay returns directly.
- **Before A:** Task 1 active/renderable validation executes outside the reservation transaction, including any one-time sample-resource validation. No personalized output enters Task 2's preview cache.
- **A:** active template identity is checked again using database-only queries, then a new event/invitation and unique operation are committed, or the existing operation is locked/refreshed and claimed. Retry does not create another event/invitation.
- **Render:** only a new transient WeddingEvent containing canonical render values is passed to the existing renderer. No JPA entity/proxy or open transaction is needed for rendering or output decoding.
- **Heartbeat:** one small scheduled executor renews only admitted renders through short transactions. Cancelled tasks are removed from its queue. It never schedules render jobs. Lost/expired leases are not resurrected.
- **B:** lock the operation, check customer ownership through the invitation, token, lease, operation/invitation PROCESSING states and current template identity/activity; publish both ready paths and both GENERATED states in one transaction.
- **Failure:** render/storage failures are recorded in a separate short transaction. Losing/stale attempts cannot overwrite another attempt's state. If failure recording itself fails, the lease permits later recovery.

The test renderer asserts `TransactionSynchronizationManager.isActualTransactionActive()` is false during real generation. `GenerationPublisher` returns only after transaction B's proxy commit boundary, allowing lost-acknowledgement reconciliation to be tested independently of a known rollback.

## 5. Staging, validation and uncertain commits

Each attempt renders into `<storage-root>/generation-<invitation-id>-<server-uuid>.stage/`. These are private temporary directories, not downloadable URLs or static resources. The existing renderer writes `invitation-<id>.png` and `.pdf` there. Client keys never become path components.

Both outputs must have exact expected normalized paths in a non-symlink directory directly under the real configured root, be non-symlink regular nonempty files, and fit the size limit. PNG metadata/pixel count is checked before full decoding, the image must decode as PNG, and PDFBox must open a one-page PDF. Defaults: 20 MiB per file and 10 million decoded PNG pixels. A best-effort 64 MiB free-space floor is checked before creating a stage directory. It is not a strict tenant/storage quota or reserved-space guarantee.

The complete directory is moved to the unique `.ready` counterpart with ATOMIC_MOVE where supported. Fallback is a non-replacing move within the same storage root, followed by validation of both destination files. If a fallback move fails or leaves unusable output, no pointers are published. No existing ready version is intentionally replaced. Directory immutability assumes storage is writable only by the trusted application/operator; protection against privileged local writers is outside this change.

Only after complete ready validation can transaction B publish paths. Private downloads now additionally require invitation status GENERATED, even if PROCESSING/FAILED rows accidentally contain paths; detail URLs are null until ready. Existing ownership and real-path checks remain authoritative. Historical generated assets and stable HTTP URLs retain their contract.

If publish/commit raises an exception, the orchestrator re-reads durable operation state:

- GENERATED: return the committed result, keep assets.
- Not complete or cannot read: retain ready files, return 503 and preserve lease/state for later same-key reconciliation.
- After lease expiry, a retry fences the old attempt and can reuse its complete, validated ready pair without another render.

**No exception path deletes stage or ready assets.** Partial/failed/ambiguous files are retained for conservative reconciliation. This intentionally prefers possible orphan retention over deleting a committed invitation. There is no claim of atomicity across MySQL and local disk.

`GenerationReconciler.dryRun()` reads at most 100 stale operations and examines at most 100 generation directories per invocation, applies a default 24-hour age grace period, and checks durable invitation path references and PROCESSING attempt references. It logs counts, not PII/keys/paths, and returns internal candidate names. Optional `app.generation.reconcile-on-start=true` runs this dry-run at startup; default is false. There is no public reconciliation endpoint, automatic re-render queue, deletion or automatic destructive cleanup. Candidate results are observational and must be freshly rechecked before any future cleanup implementation. Expired operations recover on client retry; absent a retry they remain identifiable stale records.

## 6. Migration, test isolation and rollout

Created [V011__invitation_generation_operations.sql](../src/main/resources/db/manual/V011__invitation_generation_operations.sql), additive and apply-once. It creates one operation table and preserves every existing invitation/event/customer row. Legacy invitations without operation rows remain readable/editable/shareable. No Flyway/framework dependency or automatic migration execution was added.

Docker was unavailable. A separate installed MySQL **8.4.11** process was initialized under a new `target/task3-mysql-*` directory, with `--no-defaults`, loopback bind and port **13307**, separate from development's 3306. The test-only local instance used empty-root initialization and was shut down after checks; it is not a production security configuration. Test data/logs remain ignored under target.

`scripts/SetupGenerationTestDatabase.java` refuses DDL unless server `@@datadir` exactly matches the recorded disposable directory under this workspace's target. It creates random, uniquely named `invite_task3_clean_*` and `invite_task3_upgrade_*` schemas, applies the base and V006–V010 scripts, then V011. Upgrade setup first creates a legacy customer/event/generated invitation and verifies its ID/status/file fields survive. MySQL metadata verifies customer/key uniqueness and both generation foreign keys. No schemas/tables were dropped. The script's `--shutdown` option only stops that verified disposable server.

Final tested schemas: `invite_task3_clean_2cb324fb6104` and `invite_task3_upgrade_2cb324fb6104`. All backend suite JDBC URLs were inspected and point to port 13307. Application startup with `ddl-auto=validate` passed against **both** fresh and upgrade schemas.

**Rollout:** approve/review V011 and backups → apply once to intended database → deploy backend with `app.generation.require-key=false` → deploy updated static frontend / update Postman clients → enable `require-key=true` through a reviewed configuration change before public launch. Do not restart this branch against the unmigrated development schema. Existing development datasource/JWT credentials and properties were not rewritten. The development database received no migration or test DDL.

## 7. HTTP/frontend compatibility

No creation body field or route was removed. Example keyed request:

```http
POST http://localhost:8080/api/v1/invitations
Authorization: Bearer <access-token>
Idempotency-Key: <client-generated-uuid>
Content-Type: application/json
```

```json
{"brideName":"Ananya","groomName":"Arjun","weddingDate":"2099-02-15","venue":"Palace","city":"Delhi","templateCode":"ROYAL_GOLD"}
```

| Case | HTTP / response |
|---|---|
| First completion | 201, original field names, GENERATED, stable relative PNG/PDF URLs |
| Same completed request replay | **201 reused deliberately**, identical invitation identity/URL fields; no new work |
| Existing in-progress operation | 202, same invitationId, PROCESSING, null pngUrl/pdfUrl; Location points to owned details; Retry-After: 5 |
| Same key/different meaningful payload | 409 |
| Invalid UUID/header or invalid request/template | 400; invalid initial selection creates no event/invitation |
| Capacity, backoff, render/storage failure, uncertain publication | 503; retain and retry the same key after backoff/reconciliation |
| Attempt limit | 409, operator review required |
| No header during transition | Accepted; a server-random operation key is generated internally, but separate legacy requests are **not replay-safe** |
| Missing header with require-key=true | 400 |
| Unauthorized / inaccessible private invitation | Existing 401/403/neutral 404 policy unchanged |

Generated response example: `{"invitationId":123,"status":"GENERATED","pngUrl":"/api/v1/invitations/123/image","pdfUrl":"/api/v1/invitations/123/pdf"}`. PROCESSING uses the same fields with null URLs. GET `/api/v1/invitations/123` is the existing owner-scoped status/details endpoint. Do not change a key when merely retrying an uncertain result.

The typed frontend create client sends Idempotency-Key. The form generates one UUID per logical submission, freezes its request/key for uncertain retries, treats PROCESSING as pending rather than completed, and offers an explicit confirmed “Start a new invitation” action for a genuinely separate operation. A definitive 400 permits correcting the form/new key because initial request/template validation precedes reservation. Keys/payloads are in memory: full reload/navigation/session expiry can lose this retry context; inspect existing invitations before deliberately starting again. No automatic network re-render queue is introduced. Static `app.js` was rebuilt/published so Spring Boot serves the updated client.

## 8. Automated verification and evidence

Commands used the explicit disposable URL and test credentials; no default development-database backend suite was run after adding V011.

```powershell
# Test URL was created only after the disposable-server datadir guard.
$testUrl = (Get-Content target/task3-test-url.txt -Raw).Trim()
.\mvnw.cmd -B -DskipTests compile
.\mvnw.cmd -B "-Dspring.datasource.url=$testUrl" '-Dspring.datasource.username=root' '-Dspring.datasource.password=' test
# Separately: same command with upgrade schema URL and -Dtest=InvitemagicApplicationTests
# frontend/: npm.cmd test; npm.cmd run lint; tsc -p tsconfig.json --noEmit; npm.cmd run build:backend
```

| Verification | Result | Evidence |
|---|---|---|
| Explicit backend compile; final source compiled again in full test lifecycle | PASS | `target/task3-compile.log`; `target/task3-all-tests-final.log` |
| Clean baseline + V011; unique index/FKs | PASS | `target/task3-schema-setup-final.log` |
| Upgrade baseline with legacy rows + V011 | PASS | Same log; old invitation metadata checked unchanged |
| Final complete backend suite, **no class exclusions** | PASS — **91 reported, 90 passed, 1 skipped, 0 failures/errors**, BUILD SUCCESS, 1:23 min | `target/task3-all-tests-final.log` |
| Startup/JPA validation against upgraded schema | PASS — one context test, BUILD SUCCESS, 13.384 s | `target/task3-upgrade-startup.log` |
| Same key replay/lost response, payload conflict, customer isolation, simultaneous claims and 202 | PASS | ReliableGenerationTests |
| PNG/PDF failure, retries against one identity, bounded attempts, empty/malformed/out-of-root outputs | PASS | ReliableGenerationTests |
| Transaction-B preparation failure rolls back both states; uncertain/lost acknowledgement retains assets and re-reads/replays | PASS (fault-injected boundaries; real transactions/commit in success/lost-ack case) | ReliableGenerationTests |
| Expired lease/new token; stale publisher denied; ready-stage crash recovery without another render | PASS | ReliableGenerationTests |
| No render transaction; ready-only private downloads, including accidentally populated PROCESSING paths | PASS | Instrumented real renderer + ReliableGenerationTests |
| Dry-run stale/orphan detection, referenced assets retained, no deletion | PASS | ReliableGenerationTests |
| Actual OS-created symlink rejection test | NOT RUN / SKIPPED — Windows denied unprivileged symlink creation | `symlinkedOutputCannotBePublished`; validation uses NOFOLLOW_LINKS and explicit symlink checks |
| Tasks 1/2, editing, auth/ownership, sharing, RSVP, guests and downloads | PASS | Full backend suites: 20 auth, 13 editing, eight management, catalog/resource/startup and preview cache/rate/render tests |
| Existing AuthMigrationTests | PASS **only on disposable MySQL**, not excluded this time | Full suite |
| Canonical fingerprint, hashed key/mandatory-key policy helpers | PASS | GenerationRequestTests (two tests) |
| Frontend | PASS — 27 tests, zero failures | `target/task3-frontend-tests.log` |
| Frontend lint and standalone type-check | PASS, exit 0/no diagnostics | `target/task3-frontend-lint.log`, `target/task3-frontend-typecheck.log` |
| Frontend build/static publication | PASS — 78 modules; JS 338.68 kB / gzip 104.16 kB | `target/task3-frontend-build.log` |
| Whitespace/conflict/Git checks | PASS; no unresolved paths/markers; no commits/pushes | Final Git inspection |
| Development migration, real crash/power loss/network partition, browser E2E, forced unsupported-atomic-move branch, production load | NOT RUN | Approval/scope/environment limitations; simulated durable boundaries tested instead |

Twenty new backend tests comprise 18 generation integration tests (17 passed, one OS-limited skip) and two canonicalization/key tests. The full run includes all 71 preexisting tests, including the migration test safely redirected to isolation.

Initial runs are retained for transparency: test compilation exposed ambiguous overloaded assertions; fixed with explicit long values. Failure/retry tests exposed DATETIME(6) deadline rounding; fixed in production timestamp handling. An old editing fixture used a non-phone string in an optional phone field and fake nonempty image bytes; it now supplies valid optional data and real renderer output, preserving assertions under stronger initial-generation validation. A pre-commit failure test initially injected TransactionSystemException at the wrong transaction lifecycle phase; it now injects a known runtime preparation failure to verify actual rollback, while separate tests retain unknown-commit semantics. The **final** full run above passed; earlier failed logs do not count as successes.

## 9. Changed/new files

New backend package `src/main/java/com/invitemagic/invitation/generation/`:

- `GenerationConfiguration.java`, `GenerationProperties.java` — validated policy/clock wiring.
- `GenerationRequest.java` — canonical fingerprint and key validation/hash.
- `GenerationOperation.java`, `GenerationOperationRepository.java` — durable record/locking/recovery queries.
- `GenerationTransactions.java`, `GenerationPublisher.java` — short transaction/state and post-commit boundary.
- `InvitationGenerationService.java`, `GenerationHeartbeat.java` — synchronous orchestration/admission and bounded lease renewal.
- `GenerationFiles.java` — confined staging, decode/size checks, directory publication.
- `GenerationReconciliationReader.java`, `GenerationReconciler.java` — bounded read-only dry-run.

Modified backend: `InvitationService.java` delegates creation and gates file URLs/downloads on ready state; `InvitationController.java` accepts the optional header and handles 202/Location; `InvitationRepository.java` adds reference checking; `application.properties` adds generation settings. The private renderer, editing service implementation, template/preview protections, authentication, sharing, guests and RSVP implementation files are unchanged.

Schema/tooling: added `src/main/resources/db/manual/V011__invitation_generation_operations.sql` and `scripts/SetupGenerationTestDatabase.java`.

Frontend: modified `frontend/src/api/client.ts`, `frontend/src/types/api.ts`, `frontend/src/features/invitations/InvitationPages.tsx`; updated `frontend/src/api/client.test.ts` and `frontend/src/test/flows.test.tsx`; rebuilt `src/main/resources/static/app.js`. No new frontend dependencies.

Tests: added `GenerationRequestTests.java` and `ReliableGenerationTests.java` under `src/test/java/com/invitemagic/invitation/generation/`. Updated `InvitationManagementTests.java` for constructor wiring, `InvitationEditingTests.java` for new creation validation and scoped operation cleanup, `AuthenticationAuthorizationTests.java` for scoped operation cleanup, and `TemplateCatalogIntegrityTests.java` for committed reservation fixtures and scoped teardown. No assertions were removed to hide regressions; fixture lifetimes now match committed transaction A.

Report: `docs/REMEDIATION_03_RELIABLE_GENERATION.md`.

## 10. Remaining limits and final Git state

- A filesystem and MySQL cannot be committed atomically. Local disk loss, privileged file mutation and whole-node failure still require H04 storage durability/backup/restore work. No automatic file deletion was introduced.
- Completed key records have no automatic expiry/deletion. Deleting them without a reviewed replay-retention policy could re-enable duplicate creation. Stage/ready retention also consumes disk; dry-run is a bounded first scan, not a complete paginated garbage collector.
- Lease tokens fence publication, not physical execution under every cross-node clock/partition failure. Use one instance/local store for the present deployment model; shared storage, synchronized clocks and appropriate distributed operations policy are prerequisites for scale-out.
- Initial render concurrency is bounded per JVM; there is no hard Batik/PDFBox cancellation deadline. Size/pixel checks validate output after the existing trusted rendering pipeline, not a sandbox for arbitrary uploaded SVG. Free-space checking is best-effort, not strict quota accounting.
- If attempts are exhausted, the reserved template identity is replaced/deactivated, or a publish remains uncertain, operator intervention may be required. Complete valid ready files are retained for review rather than overwritten/deleted.
- Frontend retry context is in memory and resets on reload/navigation. Postman/integrations must persist their key for uncertain outcomes. Legacy no-header callers remain explicitly non-idempotent until enforcement is enabled.
- Physical symlink coverage requires a Windows environment permitting symlink creation; code guards are present, but that one real-OS test was skipped here. Forced non-atomic move and real driver/network failure are not claimed as executed.
- The manual migration framework remains unchanged. **Development V011 approval/application is still pending; updated application startup against that schema has deliberately not been attempted.** Clean and upgrade isolated schemas passed instead.

Final branch remains `fix/reliable-invitation-generation`, HEAD remains `d6fc4a8`. Implementation, migration, tests, built frontend and report are left uncommitted/unpushed for review, with no branch/history/stash operations. Test MySQL shutdown and final status checks are recorded in local task outputs.
