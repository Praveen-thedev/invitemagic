# InviteMagic architecture and production readiness audit

Audit date: 15 November 2026. Scope: the checked-out repository and configured local MySQL database. This is an audit, not a remediation change. Application source, dependencies, configuration, schema and generated invitation assets were not changed. Existing integration tests inserted and cleaned their own synthetic fixtures; a separate metadata connection was read-only. No commits or pushes were created.

## 1. Executive summary

InviteMagic is a functioning, layered Spring Boot monolith with a React customer SPA, a relational ownership model, capability-based public sharing, and synchronous SVG → PNG → PDF generation. Authentication and customer isolation have meaningful integration coverage. Fresh verification passed **47 backend tests and 25 frontend tests**, backend compilation, frontend type-checking, production bundle generation and ESLint.

**Production readiness: suitable for continued development and a controlled, single-instance pilot; not ready for an unrestricted public SaaS launch.** The principal gaps are unrestricted expensive public preview rendering, an active catalog that advertises missing designs, non-atomic initial generation, unmanaged local file lifecycle, and manual schema deployment. These are supported by source inspection and, for the catalog, read-only database metadata. No CRITICAL vulnerability was confirmed in this audit. Passing tests do not establish exhaustive security or failure tolerance.

The current database advertises `BOTANICAL`, `ROYAL_GOLD` and `ROYAL_MAROON` as active. Only `royal-gold.svg` exists in source. `BOTANICAL` is not even in the renderer allowlist; `ROYAL_MAROON` is mapped to an absent resource. This is a concrete discrepancy between selectable products and renderable assets.

Verification limits: no fresh browser end-to-end execution, load test, penetration test, production infrastructure inspection, backup restoration, full Java dependency vulnerability scan or clean-database migration replay. The migration test was deliberately excluded because it executes DDL. Historical test logs and screenshots were not counted as fresh verification.

## 2. Actual architecture

### Technology and deployment

- Backend: Java **25**, Spring Boot **4.1.2**, Spring MVC, Spring Security OAuth2 Resource Server, Spring Data JPA and Bean Validation. Maven wrapper builds the backend. Apache Batik **1.18**, PDFBox **3.0.8**, Commons CSV **1.14.1** are explicit dependencies in [pom.xml](../pom.xml).
- Database: configured MySQL; executed tests connected successfully to **MySQL 8.4.11**, using Hibernate **7.4.13.Final**, default REPEATABLE_READ isolation. `ddl-auto=validate`, `open-in-view=false`; see [application.properties](../src/main/resources/application.properties).
- Frontend: React **19.3.1**, TypeScript **6.0.3**, React Router **7.18.5**, TanStack Query **5.107.1**, Vite **8.3.8**; Vitest **5.1.0**, Testing Library and Playwright. See [frontend/package.json](../frontend/package.json).
- Production arrangement in source: Spring Boot serves committed `static/index.html`, `app.js` and `app.css`. Vite is a development server and bundle builder. It is not a second required production application server. No independently deployed microservices, queue, distributed cache or background rendering worker is implemented.

```mermaid
flowchart TB
  subgraph Browser[React SPA]
    AuthUI[Registration / login / account]
    CatalogUI[Template catalog / preview]
    InvitationUI[Dashboard / invitations / edit / downloads]
    GuestUI[Guest CRUD / CSV / personal links]
    RsvpUI[RSVP dashboard / settings]
    PublicUI[Public i-token / g-token pages and RSVP]
    Client[Typed API client + in-memory session + Query cache]
    AuthUI & CatalogUI & InvitationUI & GuestUI & RsvpUI & PublicUI --> Client
  end
  subgraph Boot[Spring Boot single process]
    Static[HomeController / static resources]
    Security[SecurityFilterChain + AuthRequestFilter]
    AuthC[AuthController / MeController]
    TemplateC[TemplateController]
    InvitationC[InvitationController / InvitationEditingController]
    GuestC[GuestController]
    RsvpC[RsvpController]
    PublicC[PublicInvitationController / PublicGuestController]
    AuthS[AuthService / CurrentCustomer]
    TemplateS[TemplateService / TemplatePreviewService]
    InvitationS[InvitationService / InvitationEditingService]
    GuestS[GuestService]
    ShareS[InvitationShareService]
    RsvpS[RsvpService]
    ShareC[InvitationShareController]
    Repos[Spring Data repositories]
    SVG[Allowlisted SVG templates + escaped text substitution]
    PNG[Batik PNGTranscoder]
    PDF[ImageIO + PDFBox A4 PDF]
    Files[StoredInvitationFiles: canonical root confinement]
    Security --> AuthC & TemplateC & InvitationC & GuestC & RsvpC & PublicC & ShareC
    AuthC --> AuthS
    TemplateC --> TemplateS
    InvitationC --> InvitationS
    GuestC --> GuestS & ShareS
    ShareC --> ShareS
    RsvpC --> RsvpS
    PublicC --> ShareS & GuestS & RsvpS
    AuthS & TemplateS & InvitationS & GuestS & ShareS & RsvpS --> Repos
    InvitationS & TemplateS --> SVG --> PNG
    PNG --> PDF
    InvitationS & ShareS --> Files
  end
  Client -->|HTTP JSON / authorized blobs| Security
  Static --> Browser
  Repos --> MySQL[(MySQL: accounts / customers / events / templates / invitations / links / guests / RSVP)]
  PNG & PDF --> Storage[(Local configured uploads directory)]
  Files --> Storage
```

### Authentication and authorization flow

```mermaid
sequenceDiagram
  participant UI as React client
  participant API as Security / AuthService
  participant DB as UserAccount + Customer
  participant S as Owned service
  UI->>API: POST register or login, no bearer header
  API->>DB: Normalized identifier lookup / BCrypt check
  API-->>UI: HS256 access token, 900-second configured lifetime
  Note over UI: Token kept in memory, cleared on logout/expiry
  UI->>API: Private request with Authorization: Bearer
  API->>API: Verify signature, issuer, audience, timestamps, subject
  API->>DB: Reload account, enabled/locked state, role and customer
  API->>S: AccountPrincipal(userId, customerId), CUSTOMER role
  S->>DB: Scope invitation through event.customer.id
  S-->>UI: DTO or neutral 404 for inaccessible object
```

Public sharing uses a different credential: a random URL token. Only its SHA-256 hash is stored. Generic and personalized token routes are separated; access checks revocation, expiry, generated status and, for personal links, the guest's invitation and soft-deleted state. Public RSVP revalidates after obtaining the invitation lock. Public DTOs exclude account/contact/file-system data. A token holder can forward the link; this is capability access, not proof of guest identity.

### Database model

```mermaid
erDiagram
  CUSTOMER ||--o| USER_ACCOUNT : has
  CUSTOMER ||--o{ WEDDING_EVENT : owns
  WEDDING_EVENT ||--o{ INVITATION : generates
  TEMPLATE ||--o{ INVITATION : selects
  INVITATION ||--o{ SHARE_LINK : shares
  USER_ACCOUNT ||--o{ SHARE_LINK : issues
  INVITATION ||--o{ INVITATION_GUEST : invites
  INVITATION ||--o| RSVP_SETTINGS : configures
  INVITATION ||--o{ RSVP : receives
  INVITATION_GUEST o|--o{ SHARE_LINK : personalizes
  INVITATION_GUEST o|--o| RSVP : answers
```

`InvitationTemplate` maps to the actual SQL table **`templates`**. Optional `guestId`, share issuer ID and RSVP settings invitation ID are scalar fields with database foreign keys, rather than all being object associations. Anonymous/legacy RSVPs have null guest IDs. Each guest can have one canonical RSVP; an invitation can have many anonymous submissions.

### Architectural style and boundaries

Controllers generally handle HTTP/validation, services hold transactions and ownership rules, repositories handle persistence, and records separate response DTOs from entities. Package-by-feature organization is appropriate for the current scale. To-one entity graphs and explicit summary/projection queries are used rather than broad eager relationships.

Boundaries are conventions, not enforced modules. `GuestService`, `InvitationShareService` and `RsvpService` use one another's repositories; guest and sharing packages depend on each other. Editing calls a package-visible mapper in `InvitationService`. `MeController` directly accesses persistence, and guest/RSVP controllers reuse `InvitationController.pagination`. These do not establish a current security failure, but complicate independent feature changes. See finding L01.

## 3. Implemented modules and actual HTTP contracts

All API paths below are relative; `{id}` is an invitation ID. Protected endpoints require a valid CUSTOMER bearer token and ownership, not merely a numeric ID.

| Module | Implemented routes / responsibilities | Main source |
|---|---|---|
| Authentication | `POST /api/v1/auth/register`, `POST /api/v1/auth/login`; `GET /api/v1/me` | [auth](../src/main/java/com/invitemagic/auth) |
| Catalog | `GET /api/v1/templates`, `GET /api/v1/templates/{code}/preview` | [template](../src/main/java/com/invitemagic/template) |
| Invitations | `POST /api/v1/invitations`; `GET /api/v1/invitations?page=0&size=10&sort=id,desc`; `GET /api/v1/invitations/{id}`; `PATCH /api/v1/invitations/{id}`; `GET .../{id}/image`, `GET .../{id}/pdf` | [invitation](../src/main/java/com/invitemagic/invitation) |
| Generic sharing | `POST` / `GET .../{id}/share-links`, `DELETE .../{id}/share-links/{linkId}` | [sharing](../src/main/java/com/invitemagic/sharing) |
| Generic public access | `GET /api/v1/public/invitations/{token}` and `/image`, `/pdf` | [PublicInvitationController](../src/main/java/com/invitemagic/sharing/PublicInvitationController.java) |
| Anonymous RSVP | `POST /api/v1/public/shares/{token}/rsvps`, required UUID `Idempotency-Key` header | [RsvpController](../src/main/java/com/invitemagic/rsvp/RsvpController.java) |
| RSVP management | `GET .../{id}/rsvps`, `GET .../{id}/rsvps/summary`, `PATCH .../{id}/rsvp-settings` | [rsvp](../src/main/java/com/invitemagic/rsvp) |
| Guests | `POST` / `GET .../{id}/guests`; `GET` / `PATCH` / `DELETE .../{id}/guests/{guestId}`; `GET .../guests/summary`; `POST .../guests/import`; `GET .../guests/export` | [guest](../src/main/java/com/invitemagic/guest) |
| Personal links | `POST .../{id}/guests/{guestId}/share-links`; `POST .../{id}/guests/{guestId}/share-links/{linkId}/revoke` | [GuestController](../src/main/java/com/invitemagic/guest/GuestController.java) |
| Personalized public access | `GET /api/v1/public/guests/{token}/invitation`, `/image`, `/pdf`; `POST .../{token}/rsvp` | [PublicGuestController](../src/main/java/com/invitemagic/guest/PublicGuestController.java) |
| React pages | Landing, catalog/detail, register/login/account, dashboard/list/detail/create/edit, guest and RSVP management, `/i/{token}`, `/g/{token}` | [frontend/src](../frontend/src) |

Invitation detail contains `id`, `eventId`, `templateCode`, `templateName`, `status`, relative `imageUrl`/`pdfUrl`, and `LocalDateTime createdAt`. Blank/null stored paths produce null URLs. File existence is checked when downloading; a nonblank path alone does not guarantee that a detail URL currently resolves. No sensitive customer information or absolute stored paths are returned.

Customer creation/phone lookup and wedding event persistence exist internally. There are no standalone customer-phone lookup or wedding-event controllers in the current source; creation runs under the authenticated customer through invitation creation. Personalization currently means a guest salutation/seats and personal response link, using the invitation's existing image/PDF; it does not generate a separate guest-name artwork file.

## 4. Feature verification matrix

Definitions: **WORKING** means relevant tests were executed successfully in this audit, limited to their assertions. **IMPLEMENTED BUT UNVERIFIED** means source exists without fresh execution of the complete flow. **PARTIALLY IMPLEMENTED** means a material capability or contract is missing. **NOT IMPLEMENTED** means no implementation was found. Test references below link to the executed source, not historical logs.

| Feature | Classification | Evidence and limits |
|---|---|---|
| Registration/password hashing; JWT login and validation | WORKING | [AuthenticationAuthorizationTests](../src/test/java/com/invitemagic/auth/AuthenticationAuthorizationTests.java): safe DTOs, BCrypt, claims, tampered/expired/wrong issuer/audience, disabled users, invalid inputs, legacy-customer claiming rejection |
| Customer isolation, private listing/detail/download/edit | WORKING | Same suite: `listingsAndTotalsAreScopedAndAllCrossCustomerPathsAreDenied`, `creationIgnoresClaimedOwnerAndAuthorizedEditingRendersNormally`, `ownDownloadsArePrivateAndCanonicalPathEscapesAreRejected` |
| Listing pagination/default sort/404/null URLs/template fields | WORKING | Eight [InvitationManagementTests](../src/test/java/com/invitemagic/invitation/InvitationManagementTests.java), largely mocked service/repository boundaries; real graph/count test separately |
| JPA mappings and graph pagination/counts | WORKING | [InvitationRepositoryTests](../src/test/java/com/invitemagic/invitation/InvitationRepositoryTests.java) uses MySQL, checks customer is not unnecessarily initialized; application context validation passed |
| ROYAL_GOLD preview and PNG/PDF generation/download | WORKING | Auth and [InvitationEditingTests](../src/test/java/com/invitemagic/invitation/InvitationEditingTests.java) exercise real renderer, creation and previews; no other design verified |
| Active template collection as a whole | PARTIALLY IMPLEMENTED | SQL snapshot: active BOTANICAL and ROYAL_MAROON, but unsupported/missing SVG assets; H02 |
| Server preview cache | NOT IMPLEMENTED | [TemplatePreviewService](../src/main/java/com/invitemagic/template/TemplatePreviewService.java) renders every call; controller's one-hour HTTP cache header is implemented |
| Partial editing and regeneration | WORKING | Thirteen editing tests: real rendering, omitted-field preservation, invalid fields/templates, failure cleanup, outside-path rejection, concurrent conflict, old downloads during staging and copy-on-write shared event behavior |
| Generic secure sharing/revocation/expiry | WORKING | Auth integration lifecycle, malformed/expired/revoked token and cross-customer assertions; token hashes stored, raw token only at issue time |
| Anonymous RSVP and retry deduplication | WORKING | Lifecycle/validation/deadline/summary plus same-key replay, changed-payload conflict and simultaneous-click tests |
| Deduplicating one human across different anonymous keys | NOT IMPLEMENTED | New UUID means new submission; no verified guest identity. Same name is not a reliable deduplication identity |
| Guest CRUD/search/status/seats/optimistic conflicts/soft delete | WORKING | Auth integration guest CRUD, scoped access, version conflict and export assertions; no capacity/load test |
| Guest CSV import/export | WORKING | Atomic validation, duplicate handling, formula-safe export tested; 1,000-row import / 10,000 active guest limits inspected, not benchmarked |
| Personalized links and one canonical guest RSVP | WORKING | Auth integration tests cover scope separation, expiry/deletion, updates to same row and concurrency |
| React login/logout/expiry/protected routes/media and errors | WORKING | Fresh [flow tests](../frontend/src/test/flows.test.tsx) and [client tests](../frontend/src/api/client.test.ts), **mocked fetch**, not a real browser against MySQL |
| React catalog/create/edit/generic and personal RSVP serialization | WORKING | Component/client tests verify controls, pending state, retained forms, body fields and RSVP key reuse; real server integration not freshly exercised in browser |
| Complete guest dashboard/sharing UI integration | IMPLEMENTED BUT UNVERIFIED | Source and Playwright scenarios exist; fresh unit/client coverage is selective and browser suite was not executed |
| Current RSVP settings read, current guest answer read, personal-link metadata listing | NOT IMPLEMENTED | No corresponding GET contracts; UI explicitly explains settings replacement and saved link ID requirement |
| Full invitation editing prefill and account-wide dashboard analytics | PARTIALLY IMPLEMENTED | Detail DTO omits wedding text; edit UI sends entered fields only; dashboard summarizes recent invitations rather than a dedicated account aggregate |
| Responsive layout/accessibility in real browsers | IMPLEMENTED BUT UNVERIFIED | CSS media queries, labels, skip link and overflow handling inspected; Playwright source checks mobile widths, but no fresh visual/browser execution |
| Email/phone verification, password recovery, refresh-token/session management | NOT IMPLEMENTED | Current auth is registration/login plus short-lived access tokens and in-memory frontend logout. No recovery/verification endpoints |
| Durable render queue, storage reconciliation/retention, automated migrations | NOT IMPLEMENTED | No worker, managed storage adapter/GC or migration runner found |

## 5. Security findings

### Verified strengths

- [SecurityConfiguration](../src/main/java/com/invitemagic/auth/SecurityConfiguration.java) uses BCrypt cost 12, fixed HS256 decoding and a required Base64 secret of at least 32 decoded bytes. There is no fallback signing secret. JWT issuer, audience, subject, issued-at/expiry and maximum lifetime are validated. Fresh tests booted successfully; the earlier console failure about invalid Base64 was not reproduced with current test configuration.
- Roles and ownership are derived from the current database account after token validation. Disabled/locked accounts are rejected. Client-supplied role/customer claims cannot grant authority. Private lookups scope through `event.customer.id`; guest operations additionally scope guest and invitation together.
- Public endpoints are an explicit allowlist and remaining requests are denied. Public document routes serve the SPA shell, not private invitation records. Actuator is not publicly allowlisted. CSRF is disabled for the current explicit-header, stateless bearer mechanism; there are no authentication cookies to exploit through the usual cookie-based CSRF flow.
- [AuthService](../src/main/java/com/invitemagic/auth/AuthService.java) creates a new customer during enrollment and refuses unverified linking to existing phone records. Login failures use generic responses and a dummy BCrypt check for unknown identifiers.
- Share tokens have 256 random bits, URL-safe encoding, a unique hash constraint and separate generic/personal routes. Tokens and passwords are not logged by ordinary controller/security paths. DTOs exclude hashes, internal paths and public customer contacts.
- [StoredInvitationFiles](../src/main/java/com/invitemagic/invitation/StoredInvitationFiles.java) resolves real paths, confines them to the configured real root and requires regular nonempty files. Integration tests reject out-of-root paths. Files are not exposed as a static uploads directory.
- Public token responses use no-store/no-referrer controls. The [API client](../frontend/src/api/client.ts) keeps bearer tokens in headers and private in-memory state, rejects media URLs outside the configured API origin and omits browser credentials. Logout clears query state; image/PDF object URLs are released. No raw HTML injection rendering was found in the inspected React source.
- Local credential and generated-upload paths are ignored by [.gitignore](../.gitignore); the checked paths were not tracked. This is not a full Git-history secret scan.

### Findings

| ID / severity | Evidence | Impact | Recommended fix |
|---|---|---|---|
| **H01 HIGH — expensive public preview is unbounded** | `TemplatePreviewService.generatePreview` constructs/transcodes a PNG for every request inside a read transaction. `AuthRequestFilter` excludes template requests from its limiting branches. No server cache, render semaphore, timeout or per-customer generation quota exists. | Repeated uncached public GETs can consume CPU, heap, servlet threads and DB connections; browser cache headers do not bound origin work. Capacity exhaustion was not load-tested. | Cache immutable previews by template revision, coalesce concurrent misses and enforce edge/application limits plus a bounded render execution budget. Move transcoding out of DB transactions. |
| **M01 MEDIUM — abuse controls are node-local and proxy-sensitive** | [AuthRequestFilter](../src/main/java/com/invitemagic/auth/AuthRequestFilter.java): synchronized fixed-window HashMap, scan to expire entries on every request, 10,000 shared buckets, `getRemoteAddr`, 20 requests/minute on selected paths. | Limits reset per instance/restart; shared proxy IP can throttle many users; high token/path cardinality can occupy buckets. Account registration can consume a phone identifier without verification. | Set trusted proxy rules at deployment, apply shared edge/distributed budgets and per-account abuse controls, use bounded efficient expiry, and add enrollment verification without linking legacy owners by an unverified phone. |
| **M02 MEDIUM — indefinitely valid capability links are the default** | `InvitationShareService.issue`: absent expiry becomes null; maximum 365 days applies only when an expiry is supplied. Validation does not check issuer account enabled state. | A leaked/forgotten link remains usable until explicitly revoked; disabling a login does not itself withdraw previously issued public capabilities. This is a policy gap, not a demonstrated JWT/ownership bypass. | Choose a finite default expiry and explicit extension policy, define account-suspension/takedown behavior, add bulk revocation and deployment access-log/APM token redaction. Preserve hash-only storage. |
| **M03 MEDIUM — no identity recovery/verification lifecycle** | [auth DTOs/controllers/service](../src/main/java/com/invitemagic/auth) only support enrollment, login and profile read. | Contact ownership is unverified; forgotten credentials have no self-service recovery. Frontend logout does not invalidate a copied access token before expiry, although account disabling is checked on each private request. | Implement verified enrollment and audited reset/change flows with one-time hashed expiring tokens; define whether per-token revocation is needed. Retain short-lived access tokens and current DB state checks. |
| **M04 MEDIUM — production transport and operational security are unverified** | Checked-in configuration uses local HTTP and MySQL `useSSL=false`; no production profile, ingress/TLS settings or restore evidence was available. Actuator health is configured by its dependency but denied by the API allowlist. | Source defaults are development settings, not evidence of encrypted remote DB traffic, safe proxy headers, secret rotation, redacted access logs or a usable orchestrator health endpoint in production. | Provide a reviewed deployment configuration with TLS/DB verification, secret rotation, trusted headers, restricted operational probes, resource limits and alerting. Validate the deployed result rather than opening actuator broadly. |

No external user-controlled SVG upload is implemented. XML escaping and the resource allowlist materially reduce injection risk. This audit does **not** establish exploitable XXE/SSRF in the current renderer. Configure Batik to reject unnecessary external/script resources and test malicious template content before allowing third-party templates (L02).

## 6. Database findings

### Relationships, access and constraints inspected

Read-only JDBC `DatabaseMetaData` confirmed the current local tables, foreign keys and indexes; [schema-snapshot-retry.log](../target/audit/schema-snapshot-retry.log) contains only structural metadata and template codes/active flags. No customer rows, tokens or credentials were exported. The initial helper used the wrong template table name; it was corrected to the inspected `@Table(name="templates")` mapping before the successful run. This helper error was not an application failure.

Confirmed relationships include event→customer, invitation→event/template, account→customer, share→invitation/issuer/guest, RSVP→invitation/guest and settings→invitation. Unique constraints include customer phone, account normalized login/customer, template code, token hash, `(invitation_id, submission_key_hash)` and nullable `guest_id` on RSVP. Composite indexes include guest `(invitation_id, deleted, id)`, RSVP `(invitation_id, created_at, id)` and share `(invitation_id, revoked_at, expires_at)`. Nullable legacy RSVP keys/guest IDs deliberately allow multiple nulls.

DDL scripts declare role/seat/count checks. This audit inspected those declarations; JDBC index/FK metadata did not independently verify every live CHECK expression or historical migration checksum. Startup schema validation and tests do not prove complete schema equivalence.

[InvitationRepository](../src/main/java/com/invitemagic/invitation/InvitationRepository.java) fetches only event/template in listing/detail graphs, with customer isolation in predicates. The executed repository test validates paging totals and unloaded customer association. Guest pages use a left-join projection with an explicit count query; the unique guest RSVP constraint prevents multiplicative page rows. RSVP and guest summary queries aggregate in SQL. No demonstrated N+1 in these inspected list paths. No EXPLAIN/load measurements were collected for large accounts or deep offsets.

| ID / severity | Evidence | Impact | Recommended fix |
|---|---|---|---|
| **H05 HIGH — manual, untracked schema deployment** | [base SQL](../src/main/resources/db/mysql-queries.sql), [manual V006–V010](../src/main/resources/db/manual); no Flyway/Liquibase dependency or runner. Base script creates the database/tables; V009/V010 include non-repeatable ALTER/CREATE statements. `ddl-auto=validate` only validates mappings. | Fresh installation/upgrades depend on operator order and state; accidental reruns/partial deployment can diverge from application expectations, including security and deduplication constraints. Current mapped schema passing tests does not resolve deployment reproducibility. | Introduce a reviewed baseline and versioned/checksummed migration lifecycle in a separate implementation change. Test fresh install and upgrades on disposable MySQL; do not run migrations implicitly against arbitrary developer databases. |
| **M05 MEDIUM — guest and invitation association is not a composite DB invariant** | V010 adds independent `guest_id` FKs to shares/RSVP; both rows also have independent invitation IDs. Services correctly verify the association. | A future service bug/direct SQL writer could pair a guest with a different invitation while satisfying individual foreign keys. No current cross-customer API exploit was found. | Add an appropriate composite guest/invitation invariant after a data audit, and regression-test persistence rejection. Keep the existing scoped service checks. |
| **M06 MEDIUM — unbounded link history and retention** | `InvitationShareService.list` loads all invitation links then filters personal links in Java. Ten-active-link checks do not bound revoked/expired history. Guest deletion is soft; messages and contacts remain. | Generic link listing cost can grow with all personal-link history; PII and unused history accumulate indefinitely. | Filter generic links and page in SQL, define retention/erasure for guests/RSVP/share history and preserve audit facts without keeping unnecessary contact data. |
| **M07 MEDIUM — shared invitation lock is a throughput hotspot** | Guest writes/import, settings changes, revocation and RSVP writes use parent invitation pessimistic locks; NOWAIT conflicts are intentionally surfaced. Import parses and validates under the parent lock. | One busy invitation serializes otherwise distinct guests; bulk imports can temporarily cause RSVP/edit conflicts. Existing concurrency tests verify correctness for small races, not sustained throughput. | Measure lock wait/conflict rates under realistic event bursts; shorten parsing/validation critical sections and choose finer lock boundaries while retaining uniqueness and revocation guarantees. |
| **L03 LOW — mixed timestamp semantics** | Older `createdAt` fields use `LocalDateTime` with database TIMESTAMP defaults; newer share/guest/RSVP fields use `Instant`/DATETIME(6). JDBC URL sets server timezone UTC but no application-wide timestamp contract is documented. | Clients and future deployments can interpret offset-free timestamps differently; deadline/date behavior needs explicit tests across time zones. | Document a UTC instant API contract, configure JDBC/Hibernate time zones explicitly where needed and verify conversions and date-only wedding semantics. |

Manual direct guest creation permits similar/identical people; CSV duplicates are detected by normalized field tuples. This is an explicit policy distinction, not a database race finding. Generic RSVP deduplication is by request key, not guest name. Personalized RSVP uses a unique guest row and invitation locking; the executed concurrent tests confirmed one canonical row.

## 7. Rendering and storage findings

[SvgTemplateRenderer](../src/main/java/com/invitemagic/rendering/SvgTemplateRenderer.java) selects classpath resources from a fixed map. [XmlTextEscaper](../src/main/java/com/invitemagic/rendering/XmlTextEscaper.java) escapes XML special characters and filters invalid code points. Regex replacements use `Matcher.quoteReplacement`; unknown/unresolved placeholders fail. User input cannot choose an arbitrary template path. [InvitationRenderer](../src/main/java/com/invitemagic/rendering/InvitationRenderer.java) closes streams, PDF documents and content streams with try-with-resources. PDFBox embeds a raster PNG scaled onto A4; PDF text is not independently selectable vector text.

Initial generation: create event + PROCESSING invitation, flush, render PNG then PDF directly under the configured storage root, save file paths and GENERATED status, commit. This work is synchronous inside one database transaction.

Editing is stronger: [InvitationEditingService](../src/main/java/com/invitemagic/invitation/InvitationEditingService.java) reads a scoped snapshot, renders outside a transaction in a unique version directory, validates exact regular non-symlink/nonempty outputs, then locks/rechecks the snapshot and atomically updates pointers in a short write transaction. It creates an event snapshot rather than mutating a shared event. Confirmed rollback cleans unpublished output; unknown commit state retains it to avoid deleting potentially committed assets. Older assets remain readable while staging. Tests verify these behaviors.

| ID / severity | Evidence | Impact | Recommended fix |
|---|---|---|---|
| **H02 HIGH — active catalog does not match installed assets** | Successful read-only SQL reports active BOTANICAL, ROYAL_GOLD, ROYAL_MAROON. Only [royal-gold.svg](../src/main/resources/templates/wedding/royal-gold.svg) exists. Catalog and create/preview validate database activity, but do not check renderer availability; editing does. | Customers can select designs which deterministically cannot render from this checkout. Generic exception handling returns an error rather than a usable preview/invitation. This is inferred from current rows and resource resolution, not a new destructive create probe. | Make catalog activation depend on valid installed resources/placeholder validation, fail deployment validation for mismatches and align create/preview/edit behavior. Supply assets or deactivate unsupported entries in an authorized remediation, not this audit. |
| **H03 HIGH — initial generation has no file/DB compensation or retry identity** | `InvitationService.createInvitation` is transactional across CPU/I/O; `InvitationRenderer.render` writes PNG before PDF. No cleanup, staging publication protocol or creation idempotency key is present. | Render/commit failure can leave orphan/partial files after metadata rolls back. A lost successful response followed by retry can create another event/invitation. Slow rendering retains connections/locks for its duration. Failure behavior here is source-derived; editing failure tests do not prove creation cleanup. | Reuse the staged-generation approach with short transactions and a durable job/idempotency record, publish metadata only after both valid assets exist, and reconcile crashes/unknown commit outcomes. Add initial-create partial-render, commit-failure and retry tests. |
| **H04 HIGH — local storage has no managed durability or reclamation lifecycle** | Absolute local paths are saved by invitation services; storage location defaults to relative `uploads`; successful edits intentionally retain old files and event snapshots. No storage adapter, quota, collector, reconciliation/backup/restore procedure or shared-store configuration is implemented. | Different working directories/hosts or unshared replicas cannot resolve the same files. Repeated edits and failures grow disk usage; disk/node loss can remove assets while metadata still advertises them. Deployment backups may exist outside this repository but were not verified. | Use stable storage keys and a durable shared/object store or explicitly managed persistent volume. Define retention/GC with reference checks and grace periods; add quotas, orphan reconciliation, disk monitoring and tested metadata+asset restoration. |
| **L02 LOW — resource and parser hardening is implicit** | Each PNG conversion creates a default Batik transcoder; PNG is fully decoded in ImageIO then re-embedded into PDF. No explicit external-resource policy, size/pixel budget or render deadline. Current SVGs are trusted classpath resources and dynamic values are text escaped. | Future complex/untrusted designs could increase memory/CPU or external-resource exposure. Present remote injection was not demonstrated. | Keep trusted-template provenance, prohibit external/script resources, validate dimensions and budget rendering resources; test any template import path before introducing it. |
| **L04 LOW — canonical check and later open are separate operations** | `StoredInvitationFiles.resolve` validates a real path; controller later creates a FileSystemResource. | A process with write access to storage could swap a file between check and open. This requires local/storage mutation privileges; no remote path traversal was observed. | Restrict storage ownership and use immutable assets; consider opening a verified handle for streaming if the threat model includes untrusted writers. |

Concurrent initial generations normally have distinct DB IDs and file names. Edits have unique directories and locked snapshot validation; tests demonstrate a winner/conflict rather than two published edits. This does not bound the number of simultaneous renderer instances or guarantee crash recovery.

## 8. Frontend findings

Inspected all feature modules, typed API contracts, session/client, shared components, routing, CSS, Vite/publishing configuration and test scenarios. Source is in `frontend/src`; `frontend/legacy` is an archived prototype, not the current React entry point.

- Authentication is in memory; refresh/reload requires login. Private cache is cleared at logout/expiry; protected routes redirect to login. Server ownership remains authoritative.
- Requests use a trusted API origin, relative paths by default, explicit bearer flags and no cookie credentials. Production same-origin serving avoids a requirement for broad CORS. Vite has a local development proxy; an independently hosted frontend origin would need an explicit deployment CORS policy.
- Shared controls provide loading, empty, success/error states, labels and duplicate-submit guards. Protected image/PDF previews fetch authorized blobs rather than placing bearer tokens in URLs. Object URLs are cleaned up. React text nodes escape user strings.
- Catalog failures have a neutral fallback. Create/edit forms preserve inputs on failed actions. Guest UI includes pagination/search/filter, versioned edits, CSV transfer, link issue/revoke and summary. RSVP UI distinguishes anonymous estimates from canonical guest counts.
- Generic RSVP freezes a UUID and payload across retries. A new browser session/new key can submit again; no claim of verified-person deduplication is made. Personal responses update the server's canonical guest RSVP.
- Responsive CSS includes breakpoint changes and table overflow handling. Labels, status/alert messages, skip link and focus management are present. No fresh viewport, keyboard-only full-flow or assistive technology validation was executed.

| ID / severity | Evidence | Impact | Recommended fix |
|---|---|---|---|
| **M08 MEDIUM — missing read contracts limit management UX** | [RsvpManagement](../frontend/src/features/rsvp/RsvpManagement.tsx) warns current settings cannot be loaded; [Guests](../frontend/src/features/guests/Guests.tsx) requires saved link ID for personal revoke; [InvitationDetailResponse](../src/main/java/com/invitemagic/invitation/dto/InvitationDetailResponse.java) omits wedding fields. | Customers cannot inspect current RSVP settings or personal link metadata, and edit fields cannot show their saved text. Full settings replacement can unintentionally clear a deadline. | Add owned read DTOs for wedding details, settings and paginated personal-link metadata without returning raw tokens; populate forms and test integration. |
| **M09 MEDIUM — frontend artifact publication is a separate manual step** | [build-backend.mjs](../frontend/scripts/build-backend.mjs) / publishing script copy frontend assets; Maven does not build/typecheck frontend. Fresh audit bundle JS/CSS hashes match currently committed static files. | Current artifact is consistent, but a later frontend-only change can ship stale assets or skip frontend checks when Maven succeeds. | Add a CI release pipeline that builds both, verifies contracts and stages assets into the release artifact without requiring manual copying. |
| **L05 LOW — anonymous validation retry UX freezes rejected input** | [PublicInvitation](../frontend/src/features/sharing/PublicInvitation.tsx) preserves frozen key/body after an error to support safe retries. | A definitive validation failure can require explicitly starting a new submission and reentering fields; this differs from an uncertain network/server failure. | Keep the key/body for uncertain outcomes, but make correction of a definitive validation rejection explicit and preserve editable form values. Test both outcomes. |

## 9. Performance risks

There are no measured throughput or latency claims in this audit. Risks to measure, in priority order:

1. H01/H03: synchronous rendering on request threads, preview cache misses and database transactions held during initial generation. PNG decoding/PDF embedding increases per-request memory.
2. M07: per-invitation write lock contention during an RSVP burst or CSV import. NOWAIT prevents indefinite lock waits but can increase visible 409 conflicts.
3. M06: generic share history loads personalized/revoked history before Java filtering; row count is not bounded by active-link limits.
4. Guest search uses case-insensitive substring `LOWER`/`LOCATE`, which normal B-tree indexes do not directly accelerate. Current 10,000 active guest cap bounds one invitation but not global data/history.
5. Guest export pages at 100 rows with Page/count queries and then buffers the complete CSV in memory. This avoids per-guest RSVP queries, but is not streaming and retains a read transaction; benchmark near the supported limit before optimizing.
6. M01: synchronized O(bucket-count) limiter cleanup and a shared bucket ceiling; DB account lookup on every private request also consumes a predictable query budget in exchange for immediate account-state enforcement.
7. Offset pagination can degrade for deep account history. Current invitation/event FK indexes exist; evaluate representative scoped sort plans before adding speculative indexes or cursor APIs.

## 10. Automated verification and actual results

Executed locally on 15 November 2026. Output logs are under ignored `target/audit/` and remain local artifacts, not committed report dependencies required to understand the conclusions.

| Command / check | Actual outcome | Output |
|---|---|---|
| `./mvnw.cmd -B -DskipTests compile` | **BUILD SUCCESS**, 3.837 s; compiler reported classes up to date | [backend-compile.log](../target/audit/backend-compile.log) |
| `./mvnw.cmd -B '-Dtest=*,!AuthMigrationTests' test` | **BUILD SUCCESS**, 56.871 s; **47 tests, 0 failures, 0 errors, 0 skipped within selection** | [backend-tests.log](../target/audit/backend-tests.log) |
| `node node_modules/typescript/bin/tsc -p tsconfig.json --noEmit` (frontend) | Exit **0**, no diagnostics | [frontend-typecheck-retry.log](../target/audit/frontend-typecheck-retry.log) |
| `node node_modules/vite/bin/vite.js build --outDir ../target/audit/frontend-dist --emptyOutDir false` (frontend) | Exit **0**, built 78 modules in 307 ms; JS 337.76 kB / gzip 103.89 kB; CSS 14.07 kB / gzip 3.93 kB | [frontend-build.log](../target/audit/frontend-build.log) |
| `npm.cmd run lint` (frontend) | ESLint exited **0**, no diagnostics | [frontend-lint.log](../target/audit/frontend-lint.log) |
| `npm.cmd test` (frontend) | **2 files passed, 25 tests passed**, 4.46 s | [frontend-tests.log](../target/audit/frontend-tests.log) |
| `npm.cmd audit --json` (frontend) | Exit **0**, **0 reported vulnerabilities**, 264 dependencies in npm metadata | [npm-audit.json](../target/audit/npm-audit.json) |
| Read-only JDBC metadata + template catalog snapshot | Corrected helper exited **0**; nine mapped tables' FK/index metadata and active template codes read | [schema-snapshot-retry.log](../target/audit/schema-snapshot-retry.log) |
| SHA-256 of audit bundle vs served static JS/CSS | Both pairs match | `app.js`: `D6F233F5A8F0DCB2F16265A9039115C179EB50452D83CE44812C1E7BBCE6E77E`; `app.css`: `9AFB719A1B8874AA787DB9AB07586F16E740A21731FAA888FDD5FBCCD811A907` |

Backend breakdown:

| Suite | Tests passed |
|---|---:|
| AuthenticationAuthorizationTests | 20 |
| AuthRequestFilterTests | 2 |
| InvitationEditingTests | 13 |
| InvitationManagementTests | 8 |
| InvitationRepositoryTests | 1 |
| FrontendRoutingTests | 1 |
| FrontendTests | 1 |
| InvitemagicApplicationTests | 1 |
| **Total executed** | **47** |

**Excluded/not executed:** `AuthMigrationTests` contains a test that executes the V006 CREATE TABLE script; excluded to obey the audit's no-schema-change constraint. This is one deliberately unexecuted test, separate from Maven's zero skipped count for the selected suites. Playwright real-backend flow creates persistent accounts/records and lacks a complete isolated fixture teardown, so it was not run against the configured database. The production browser scenario also was not run; no browser launch/visual success is claimed. No new dependencies were installed. No Maven clean or frontend publish step was used, and build output went to a new audit directory without deleting existing files.

**Audit command corrections:** the first type-check invocation combined `-b` and `--tsBuildInfoFile`, producing TS5094. The corrected project/noEmit invocation above passed; this was an audit invocation error, not a source compilation defect. The metadata helper initially queried `invitation_templates`, failed because the actual table is `templates`, and was corrected before the successful snapshot. Original failed-attempt logs are retained. No result relies on those failed attempts. Shell batches alone are not treated as proof of each subcommand's success; result logs and corrected individual command exit codes were inspected.

**M10 MEDIUM — test/deployment isolation gap:** [AuthMigrationTests](../src/test/java/com/invitemagic/auth/AuthMigrationTests.java) executes DDL against the configured datasource; backend integration tests use the developer MySQL instance and clean their fixtures; [real-backend.spec.ts](../frontend/e2e/real-backend.spec.ts) leaves persistent accounts. Impact: default test execution can mutate a non-disposable environment, and safe repeatable release verification is incomplete. Recommended fix: a disposable MySQL test database with least-privileged runtime credentials, explicit migration-test phase, isolated browser fixtures and CI that runs backend, frontend and release-serving checks together. Existing successful fixture-based tests are evidence of behavior, not proof of production-data test isolation.

## 11. Production-readiness assessment

| Area | Assessment |
|---|---|
| Authentication/customer isolation | Strong current foundation; relevant malicious-token and cross-customer tests passed. Recovery/verification, distributed abuse controls and deployed security configuration need work. |
| Invitation and guest business behavior | Core ROYAL_GOLD flows, edit safety, canonical guest replies and retry deduplication verified by tests. Active catalog inconsistency is a release blocker. |
| Data access | Scoped queries, useful constraints, projections and to-one graphs are sound. Schema deployment, retention and scale verification are incomplete. |
| Rendering and storage | Editing publication is carefully staged. Initial creation and storage lifecycle need equivalent failure guarantees and operational durability. |
| Frontend | Buildable and tested at component/client level; current served JS/CSS match source build. Full real-browser integration and some read contracts remain unverified/incomplete. |
| Operations/release | No verified production deploy, distributed storage/limits, disaster recovery or integrated isolated CI. Actuator presence alone is not operational readiness. |

Severity meaning: **CRITICAL** = confirmed immediate severe compromise/data loss requiring emergency action; **HIGH** = substantial release-blocking availability, correctness or deployment risk; **MEDIUM** = meaningful reliability/security/scale/UX gap; **LOW** = hardening or maintainability improvement. **No CRITICAL finding was confirmed.** No certificate, cloud backup, proxy, secret-manager or Git-history guarantee can be inferred from application source alone. npm's clean report covers its dependency graph at execution time, not Java dependencies or all supply-chain threats.

## 12. Prioritized remediation backlog

No fixes below were applied during this audit. Schema, infrastructure or contract changes should be separate reviewed work with regression verification.

| Priority | Engineering task | Acceptance evidence |
|---|---|---|
| **1** | **Make the catalog renderable and bound preview/render work** — H01, H02 | Every active template passes a real preview + PNG/PDF smoke test; missing assets fail activation/deployment validation. Server-side revisioned cache with concurrent miss coalescing; preview abuse/resource limits verified under load. |
| **2** | **Give initial generation staged publication and idempotency** — H03 | Render outside long DB transactions; short commit publishes two validated assets; retry returns the same creation result. Tests cover PNG/PDF failure, commit failure, lost response, competing requests and crash reconciliation without deleting committed output. |
| **3** | **Manage asset durability and retention** — H04, M06 | Stable keys resolve from all replicas; asset+DB restore succeeds; disk/quota alerts and reference-safe orphan/old-version reclamation are tested. Guest/contact/history retention and erasure have an explicit policy. |
| **4** | **Make schema upgrades reproducible** — H05, M05 | Versioned baseline/upgrade runner with checksums; disposable MySQL fresh-install and upgrade tests verify FKs/indexes/checks and canonical RSVP constraints. No runtime schema mutation from ordinary app startup or unrelated tests. |
| **5** | **Create an isolated release verification and deployment gate** — M01, M04, M09, M10 | Disposable backend/browser fixtures, fresh end-to-end tests, one frontend/backend artifact pipeline, Java and npm dependency checks, deployed TLS/proxy/log redaction/health/resource-limit checks and representative RSVP/render load evidence. |
| 6 | Verified enrollment and account recovery; explicit share expiry/suspension policy — M02, M03 | One-time expiring recovery/verification token tests; no unverified legacy linking; suspension/revocation and finite-expiry policy tests. |
| 7 | Add safe management read contracts and populate forms — M08, L05 | Wedding details/settings/personal-link metadata reads are owner scoped; no raw-token recovery; edit/settings/retry UX integration tests pass. |
| 8 | Optimize measured hot paths — M06, M07 and section 9 | SQL-side filtered/paged links; representative query plans and load tests; import work outside prolonged locks where safe; concurrency guarantees preserved. |
| 9 | Enforce feature boundaries and harden template/storage interfaces — L01, L02, L04 | Shared pagination utility, explicit module-facing operations instead of reciprocal repository access, immutable storage policy and adversarial template/path tests. |
| 10 | Standardize time contracts — L03 | UTC API timestamp documentation and cross-time-zone deadline/date tests. |

**L01 LOW — module boundaries are informal:** evidence is reciprocal guest/sharing dependencies, cross-feature repository access and controller pagination reuse described in section 2. Impact is increased change coupling and a greater chance of bypassing feature invariants in future code. Recommended fix: introduce focused module operations and shared request validation as features evolve; a microservice split or broad refactor is not needed to address the current production blockers.

### Audit artifacts and scope preservation

New review deliverable: `docs/ARCHITECTURE_AUDIT.md`. Non-destructive local artifacts: `target/audit/` logs, a read-only metadata helper, type/build outputs and the ordinary Maven/Vitest generated test outputs. No application fixes, dependency changes, schema changes, commits or pushes are part of this audit.
