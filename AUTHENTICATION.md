# Milestone 6: authentication, customer authorization, and dashboard

## Inspection and design

The project uses Java 25, Spring Boot 4.1.2, Hibernate 7.4.13.Final, and MySQL 8.4.11.
Boot dependency management supplies Spring Security 7.1.2 and Nimbus JOSE JWT 10.9.1.
Before this milestone there was no authentication, ownership enforcement, or migration framework.
Customer.phoneNumber is unique; WeddingEvent points to Customer; Invitation points to an event
and template. Milestone 5 copies event snapshots rather than mutating shared event rows.
Existing rendering, storage location, file naming, statuses, and edit transaction design are retained.

UserAccount is a separate login identity with a unique normalized email-style login,
BCrypt password hash (cost 12), enabled/locked flags, CUSTOMER/ADMIN role, database timestamp,
and unique foreign key to Customer. Accounts are never serialized as API responses.
Public registration always creates CUSTOMER. ADMIN is reserved: there is no admin endpoint,
bootstrap account, or implicit admin bypass on customer APIs.

## Database and local setup

Apply `src/main/resources/db/manual/V006__user_accounts.sql` once using an authorized database
operator before starting this version. For example in the MySQL client:

```sql
USE invitemagic;
SOURCE D:/Projects/invitemagic/src/main/resources/db/manual/V006__user_accounts.sql;
```

The migration adds only user_accounts and its primary/unique keys, role constraint, and
customer foreign key. It does not modify/backfill existing customer, event, invitation,
template, or file data. IF NOT EXISTS permits rerunning it, but does not repair an incompatible
pre-existing user_accounts table. Startup still uses `ddl-auto=validate`. There is no silent
schema auto-update. Track this migration in your deployment change log; adopt Flyway/Liquibase
with a reviewed baseline in a later deployment change rather than auto-baselining existing data.

The migration was applied to this local database, and counts in all four business tables were
checked before/after. Tests also reapply it and verify business/account row counts are unchanged.

The previous database username/password were moved out of application.properties to the
gitignored `.invitemagic-local.properties` file in the project root. This is local development
configuration only. Do not commit or distribute it. Environment variables override these
values. For deployments provide `INVITEMAGIC_DB_USERNAME` and `INVITEMAGIC_DB_PASSWORD` via
secret management. If credentials were previously committed, rotate them independently.

JWT signing requires `INVITEMAGIC_JWT_SECRET`: base64-encoded cryptographically random bytes,
at least 32 bytes. There is deliberately no default key. In a PowerShell session, generate a
development key without printing it:

```powershell
$env:INVITEMAGIC_JWT_SECRET = [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
.\mvnw.cmd spring-boot:run
```

For IntelliJ, set this variable through the run configuration's environment/secret facilities.
Use a persistent managed key in deployment; generating a fresh key for each process invalidates
existing tokens and breaks multi-instance verification. Never commit the key. Optional variables:
`INVITEMAGIC_JWT_ISSUER` (default https://invitemagic.local) and `INVITEMAGIC_JWT_AUDIENCE`
(default invitemagic-api). Configure the deployment issuer consistently. Token lifetime is 900
seconds; the validated configuration permits 60–900 seconds.

Tests generate their own in-memory random key through AuthTestInitializer. They require the
configured MySQL database and applied migration; they do not use or persist production keys.

## API contracts and compatibility changes

Base URL for Postman: `http://localhost:8080`. Deploy over HTTPS.

| Method | Route | Access |
| --- | --- | --- |
| POST | /api/v1/auth/register | Public; rate limited |
| POST | /api/v1/auth/login | Public; rate limited |
| GET | /api/v1/me | CUSTOMER |
| GET | /api/v1/me/invitations | CUSTOMER; own paginated data |
| POST | /api/v1/invitations | CUSTOMER; owner taken from principal |
| GET | /api/v1/invitations | CUSTOMER; own paginated data |
| GET | /api/v1/invitations/{id} | CUSTOMER; owner only |
| PATCH | /api/v1/invitations/{id} | CUSTOMER; owner only; edit and regenerate |
| GET | /api/v1/invitations/{id}/image | CUSTOMER; owner only |
| GET | /api/v1/invitations/{id}/pdf | CUSTOMER; owner only |
| GET | /api/v1/templates | Public active catalog |
| GET | /api/v1/templates/{templateCode}/preview | Public active sample PNG |
| GET | / | Public existing welcome message |

All other routes are denied, including actuator/admin routes. Actuator is not an admin API.
There is no separate regeneration route: Milestone 5's PATCH performs regeneration.

**Intentional compatibility changes:** all personal routes now require bearer authentication;
global invitation listings become customer-scoped; no legacy phone-based customer linking occurs.
For creation, phoneNumber/customerName are optional deprecated business fields, validated if
supplied, and ignored for ownership/profile changes. Existing well-formed creation payloads still
work after adding authentication. Extra claimed customerId fields cannot affect ownership.
The response shapes, template selection, download URLs/content types, and rendering pipeline
remain unchanged. Legacy invitations without a verified account link are inaccessible to users.
Unknown/inactive template codes in preview requests now return 400 rather than an uncontrolled exception.

### Register

`POST /api/v1/auth/register`, `Content-Type: application/json`:

```json
{
  "login": "customer-a@example.test",
  "password": "choose-your-own-long-password",
  "displayName": "Customer A",
  "phoneNumber": "919876543210"
}
```

Use your own password; no example credential creates a seeded account. Login is normalized
to lowercase and must be an ASCII email-style identifier, maximum 190 characters. Passwords
must be 12–64 printable ASCII characters, including spaces; no forced composition rule.
Display name is nonblank, maximum 150. Phone is 10–15 digits, optionally prefixed with +;
the + is removed for storage and both legacy representations are checked before registration.
Unknown registration fields (including role and customerId) are rejected.

Response **201**: `{"id":123,"displayName":"Customer A","role":"CUSTOMER"}`.
Here id is the stable account ID, not a client-selected customer ID. Duplicate login or phone,
including an unlinked legacy customer's phone, returns generic **409** with no claim/login hint:
`{"status":409,"detail":"Unable to complete request with these details", ...}`.
Unique constraints and a transaction prevent partial customer/account creation on races.

Phone/email verification is not implemented. Registration creates only a new profile; it never
claims a profile by presenting a phone number. Unverified users can reserve unused identifiers;
verification/recovery is required before treating those identifiers as proven contact ownership.

### Login

`POST /api/v1/auth/login`, JSON:

```json
{"login":"customer-a@example.test","password":"choose-your-own-long-password"}
```

Response **200**:

```json
{"accessToken":"<JWT>","tokenType":"Bearer","expiresIn":900}
```

Wrong password, unknown login, disabled account, and locked account return the same **401**
`Invalid credentials` message. Unknown accounts also perform a BCrypt comparison. Validation
errors return 400. Credentials/tokens are not logged; credential DTO toString methods are redacted.

### Dashboard, generation, and editing

For every personal request use `Authorization: Bearer <accessToken>` (Postman Bearer Token tab).

- `GET /api/v1/me` returns `{"id":123,"displayName":"Customer A","role":"CUSTOMER"}`.
- `GET /api/v1/me/invitations?page=0&size=10&sort=id,desc` and the original
  `GET /api/v1/invitations` return the same customer-scoped Spring Data page.
- Pagination remains zero-based, default size 10/ID descending, maximum size 100, validated sorts.
- `POST /api/v1/invitations` accepts the existing wedding/template fields:

```json
{
  "brideName":"Ananya",
  "groomName":"Arjun",
  "weddingDate":"2099-02-15",
  "venue":"The Grand Palace",
  "city":"New Delhi",
  "templateCode":"ROYAL_GOLD"
}
```

It returns the existing **201** `{invitationId,status,pngUrl,pdfUrl}` response and always uses
the account's Customer. The renderer and PROCESSING -> GENERATED workflow are preserved.

`PATCH /api/v1/invitations/1` with `{"venue":"Updated Palace"}` edits/regenerates under the
same ID and returns existing detail fields on **200**. Milestone 5 omission/null rules,
copy-on-write events, version directories, rollback cleanup, and 409 conflict handling remain.

Missing/invalid tokens return **401**; authenticated privileged/unsupported route access returns
**403**; missing/non-owned invitations return identical **404** errors without metadata or paths.
PNG/PDF lookups are authorized before paths are read. Real/canonical paths must remain inside
the real storage root; absent, empty, nonregular, outside-root or symlink-escaping files return
404. Download headers and content types are preserved.

## Security decisions and deployment limits

Spring Security's supported JWT decoder verifies HS256 signature, exact issuer, audience,
expiration (no expiry grace), issue time, subject shape, and bounded token lifetime. Only a
stable account ID is used as subject. Current enabled/locked state, role, and Customer link are
loaded from the database on every bearer request; JWT role/customer claims are not trusted.
Changing account flags immediately blocks existing tokens. Role changes take effect immediately.

Authentication is stateless and exclusively through explicit Authorization headers. Form login,
HTTP Basic, session authentication, request caching, and logout endpoints are disabled. CSRF is
disabled for this bearer-only API because no cookie/session credentials are accepted. Revisit
CSRF protection if cookie-based credentials are introduced. No cross-origin allowlist is added:
use same-origin clients; configure exact trusted origins when a browser frontend is deployed.

Personal/auth responses, including PNG/PDF downloads and security errors, get
`Cache-Control: private, no-store`. Public sample previews retain their existing public cache
headers. Never expose uploads through a public static directory/reverse-proxy alias.

The auth filter limits combined registration/login attempts to 20 per remote IP per 60-second
fixed window, including successful attempts. It returns 429 and Retry-After: 60 and bounds its
in-memory tracking to 10,000 IPs. Forwarded headers are not trusted. This is single-instance
mitigation, not distributed or per-account protection. A controlled reverse proxy/gateway must
enforce shared throttling and trusted client-IP handling in production; otherwise all proxied
users may share one bucket. Application restarts reset the local limiter. Avoid logging auth
request bodies or Authorization headers at the proxy/APM layer.

Logs use event names and stable internal IDs for authentication success/failure and failed
invitation access. Login/phone/password/token values are omitted. There are no admin operations
to audit in this milestone. To support admins later, provision/promote only through a reviewed
trusted operational workflow with an audit record; never expose role promotion in registration.
ADMIN currently grants no bypass and cannot use ordinary customer routes.

Access tokens only: no refresh tokens or per-token revocation/logout are implemented. Re-login
after expiry. Disable/lock accounts to block them immediately, or rotate the signing key to
invalidate all tokens. Protect the symmetric signing key; every verifier with this key can mint
tokens. A managed asymmetric issuer is a possible later improvement.

Legacy claiming/migration must verify contact ownership through an actual OTP/identity process
or a trusted operator reviewing evidence. In a transaction, enforce the unique account/customer
link, audit operator/evidence/reference, and reject conflicting mappings. No claim endpoint or
automatic backfill is implemented here. Do not manually infer ownership from submitted phones.

Before public release: TLS, least-privilege DB credentials (not the local developer account),
secret/key management and rotation, verified contact enrollment/recovery, distributed brute-force
controls, proxy/header/cache configuration, and operational audit/monitoring need deployment work.
This milestone is a security foundation, not a claim that the deployment is production secure.

## Verification

Run `./mvnw.cmd -B test` after applying the migration. The original service/repository/editing
tests were adapted to supply authenticated test identities and assert customer-scoped queries.
New integration tests use real JWTs and the full Spring Security MockMvc filter chain, real
MySQL, temporary storage, and real rendering for authenticated create/edit regression checks.
They cover duplicate registration, no legacy claiming, encoded passwords, valid/wrong/expired/
tampered/malformed/unsupported-algorithm/missing-audience tokens, account flags, two customers'
listing totals/IDOR, owner spoofing, denied admin escalation, public templates/previews,
private downloads, canonical confinement, and additive migration preservation. The local limiter
is tested separately. Test rows are cleaned afterward; MySQL auto-increment counters advance.

Automated tests exercise the two-user Postman scenario; the Postman desktop application itself
was not driven. To repeat manually, register A and B with unused logins/phones, log in both,
create an invitation with each token, verify each listing contains only its own result, then
as A request B's details/image/pdf/PATCH: all return 404. Send B's phone/customerId while creating
as A: the resulting invitation still belongs to A. Try missing/invalid tokens (401), admin paths
(403), and public catalog/ROYAL_GOLD preview without a token (200).

See `target/milestone6-test.log` for the actual final Maven result. No performance/load or
external penetration testing was performed. Tests do not verify OTP/recovery/refresh-token
features because those are out of scope. Suggested next milestone: verified account linking
and recovery, followed by explicit expiring public share links with their own access policy.

Final verification in this workspace: `./mvnw.cmd -B test` completed with BUILD SUCCESS;
34 tests ran, with 0 failures, 0 errors, and 0 skipped. Production and test sources compiled
as part of that run. Initial test adaptation failures were corrected before this final run.
The migration was also applied to the local database before the integration tests, with
existing business-table counts unchanged.

## File inventory

New production files under `src/main/java/com/invitemagic/auth/`:

| File | Change |
| --- | --- |
| UserAccount.java | Separate account entity, role/flags, unique Customer ownership |
| UserAccountRepository.java | Account lookups with customer fetch graph |
| AccountPrincipal.java | Stable account/customer identity from verified token conversion |
| CurrentCustomer.java | Service-layer authenticated customer requirement and denied-resource audit |
| JwtProperties.java | Validated signing/issuer/audience/lifetime settings |
| SecurityConfiguration.java | BCrypt, JWT encoder/decoder, route rules, stateless security chain |
| SecurityResponses.java | Sanitized filter-layer 401/403/429 responses |
| AuthRequestFilter.java | Private no-store headers and bounded IP auth throttling |
| AuthService.java | Transactional registration, generic login, short-lived tokens |
| AuthController.java | Public validated registration/login contracts |
| MeController.java | Current profile and scoped invitation dashboard |
| ApiExceptionHandler.java | Sanitized API validation/auth/conflict/unexpected errors |
| dto/RegisterRequest.java | Registration policy, no role/customer assignment |
| dto/LoginRequest.java | Credential validation/redaction |
| dto/TokenResponse.java | Bearer token response/redacted toString |
| dto/ProfileResponse.java | Safe account profile response |

Other production/configuration changes:

| File | Change |
| --- | --- |
| pom.xml | Boot-managed security/resource-server starters and security test support |
| .gitignore | Excludes local credential properties |
| .invitemagic-local.properties | Local-only existing DB credentials; ignored, not a deployable source artifact |
| application.properties | Required external secrets, issuer/audience/lifetime, SQL logging disabled |
| db/manual/V006__user_accounts.sql | Additive account table/indexes/FK/check migration |
| customer/Customer.java | Display-name getter for safe profile response |
| invitation/InvitationRepository.java | Scoped list/detail/download and publication-lock queries |
| invitation/InvitationService.java | Principal-owned creation, scoped reads, canonical safe downloads |
| invitation/InvitationEditingService.java | Scoped read and locked publication, preserving staged rendering |
| invitation/InvitationController.java | Shares existing pagination parsing with dashboard |
| invitation/dto/CreateInvitationRequest.java | Legacy customer fields optional; ownership always server-side |
| template/TemplatePreviewService.java | 400 for invalid/inactive public sample requests |
| AUTHENTICATION.md | This setup/security/contract/change report |
| INVITATION_MANAGEMENT.md, INVITATION_EDITING.md | Updated security notes point to Milestone 6 |

Tests:

| File | Change |
| --- | --- |
| AuthTestInitializer.java | Random test-only JWT key and explicit test principals |
| auth/AuthenticationAuthorizationTests.java | Full-filter real-JWT ownership/security/regression integration coverage |
| auth/AuthRequestFilterTests.java | Auth throttling and cache/header checks |
| auth/AuthMigrationTests.java | Migration is additive/repeatable, business/account counts preserved |
| InvitemagicApplicationTests.java | Test key initialization |
| invitation/InvitationManagementTests.java | Scoped query expectations and current-customer dependency |
| invitation/InvitationRepositoryTests.java | Authenticated identity for service mapping test |
| invitation/InvitationEditingTests.java | Authenticated identity including concurrent worker threads |
