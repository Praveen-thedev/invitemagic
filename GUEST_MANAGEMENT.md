# Milestone 9: guest management and personalized invitations

## Reconciliation and rollout

This project uses Java 25, Boot 4.1.2, Hibernate 7.4.13, MySQL, and manual versioned SQL
migrations with `ddl-auto=validate`. Customer ownership comes from the authenticated account;
Invitation -> WeddingEvent -> Customer is unchanged. Template/rendering and copy-on-write event
regeneration are unchanged. There is no frontend or guest directory in earlier milestones.

V010 adds invitation_guests and nullable guest_id references on the existing share and RSVP
tables. It does not create parallel token/RSVP tables, backfill identities, match names, modify
old ownership or delete old data. A unique RSVP guest_id ensures one canonical response per guest;
NULL allows all previous anonymous responses to coexist. Guest-specific responses use the same
RSVP enum and settings: ATTENDING (= accepted), DECLINED, MAYBE; PENDING means no response yet.
The guest status filter also accepts ACCEPTED as an alias for ATTENDING.

Apply `src/main/resources/db/manual/V010__invitation_guests.sql` once after V006–V009 before
starting this release. It was applied to the local MySQL database. MySQL DDL is not transactional:
if an operational migration partially fails, inspect completed statements before resuming; do
not blindly rerun or drop tables. Existing RSVPs/share links retain NULL guest_id and their
previous contracts. Startup validates mappings rather than silently changing schema.

## Owner API and examples

Base: `http://localhost:8080/api/v1/invitations/1/guests`.
Every private request requires the owner's `Authorization: Bearer <JWT>`. Account/customer IDs
are never accepted as proof of ownership; nested invitation, guest and link associations are
checked. Other customers receive 404, unauthenticated callers 401, and reserved ADMIN receives
no implicit bypass.

| Method | Suffix | Behavior |
| --- | --- | --- |
| POST | empty | Create, 201 |
| GET | empty | Paginated active guests, 200 |
| GET | /{guestId} | Active guest detail, 200 |
| PATCH | /{guestId} | Partial editable fields plus required version, 200 |
| DELETE | /{guestId} | Soft delete, 204 (subsequent requests return 404) |
| POST | /import | Multipart `file`, all-or-nothing import, 200 |
| GET | /export | Sensitive CSV download, 200 |
| GET | /summary | Active guest/current RSVP aggregate, 200 |
| POST | /{guestId}/share-links | Issue one-time personalized token, 201 |
| POST | /{guestId}/share-links/{linkId}/revoke | Revoke this guest's link, 204 |

Create JSON:

```json
{"guestName":"Rahul Sharma","email":"rahul@example.test","phoneNumber":"+919876543210","householdName":"Sharma family","invitedSeats":2}
```

Name is required/nonblank and at most 150 characters. Names and optional fields are trimmed.
Email is optional, validated, lowercased, max 190. Phone is optional and must use `+` followed
by a nonzero country digit and 7–14 more digits; formatting characters are rejected. Household
is optional/max 150. Seats default to 1, bounded 1–20. No name/email global uniqueness exists.
Direct create permits intentional duplicates; CSV duplicates have a separate review policy.
There is a 10,000 active-guest limit per invitation, bounding import/export work.

Owner DTOs contain id, guestName, email, phoneNumber, householdName, invitedSeats, status,
attendingCount, createdAt, updatedAt, version. Public DTOs never contain private contacts.

Patch JSON: `{"guestName":"Rahul S.","version":0}`. Use the latest returned version on each
edit. Omitted/null editable fields remain unchanged; empty optional contact/household strings
clear them. Blank names are rejected. Unknown patch fields are rejected. Version mismatch or
concurrent write returns 409. Reducing seats below the current confirmed count returns 409.
The guest's invitation and response cannot be reassigned through PATCH. Deletion is soft:
history/contact data is retained for the owner audit record, tokens become unusable, active
roster/export/summary excludes the guest. There is no restore or physical-erasure API yet.

List: `?page=0&size=20&status=PENDING&search=Rahul`. Search is literal, case-insensitive for
name/email and literal for phone (no wildcard interpretation), max 190. Size 1–100, page >=0,
bounded offset, default ID descending. Allowed explicit sorts: id or createdAt, asc/desc;
ID descending is appended as a stable tie-breaker. Status: ALL/PENDING/ATTENDING/ACCEPTED/
DECLINED/MAYBE. Filtering and page totals run in the database. Contact search stays owner-only.

Summary example:

```json
{"totalGuests":1,"pendingGuests":0,"acceptedGuests":1,"declinedGuests":0,"maybeGuests":0,"invitedSeats":2,"confirmedAttendees":2}
```

Totals come from one grouped-style aggregate query over active guest rows and each guest's
single current RSVP. Legacy anonymous records are deliberately excluded from guest summaries;
they were never matched to a guest. The existing invitation RSVP summary includes anonymous
records plus active guests' canonical responses, and excludes deleted guests' canonical rows.
The existing owner RSVP list retains response history, including deleted guests, for review.
These numbers are self-reported estimates, not verified attendance or identity.

## Personalized public links and RSVP

Issue with POST /{guestId}/share-links and `{}` or no body, or an optional
`{"expiresAt":"2027-01-31T18:29:59Z"}` (future, max 365 days). Response is the existing
sharing DTO `{id,shareUrl,token,expiresAt}`. Save token once; it cannot be recovered. Relative
shareUrl points to the JSON API, not a guest-facing HTML webpage. Up to 10 active links per
guest are allowed, independent of the generic invitation's 10-link limit. All links for a
guest update the same current response. Creating a link requires GENERATED with safe files.

Anonymous routes:

- `GET /api/v1/public/guests/<token>/invitation` -> `{salutation,invitedSeats,invitation}`.
  Nested invitation includes couple names, wedding date, venue/city, token-scoped image/pdf
  URLs only. No roster, email/phone, account ID, guest ID, token hashes or server paths.
- `GET /api/v1/public/guests/<token>/image` and `/pdf` stream the existing safe files with
  fixed filenames. Personalization is the JSON salutation; the SVG/PNG/PDF design is unchanged.
- `POST /api/v1/public/guests/<token>/rsvp` -> 200 `{id}`:

```json
{"response":"ATTENDING","attendeeCount":2}
```

Use the actual existing enum ATTENDING rather than the illustrative ACCEPTED payload in the
specification. DECLINED and MAYBE require zero. ATTENDING requires 1..min(invitedSeats,
rsvpMaxPartySize). RSVP settings must be enabled and the deadline unpassed. Public JSON cannot
specify arbitrary guestId, invitationId, name/contact or account ID; unknown fields are rejected.

This endpoint is a canonical update, not create-only: retries/resubmissions update the same
response row and keep its ID. It does not require the anonymous Idempotency-Key header.
Last successful serialized update wins. Conflicting simultaneous attempts may receive 409;
retry the desired response. The database unique guest constraint and common parent invitation
lock prevent double counting. Updated timestamps are server-managed; no historical response
versions are collected. Seat changes, revocation, deletion, and guest RSVP updates coordinate
through the same invitation lock. Current share/guest rows are refreshed under locks to avoid
stale repeatable-read authorization decisions.

Generic invitation tokens cannot call personalized routes. Personalized tokens cannot use
generic public sharing/anonymous RSVP routes or protected management APIs. Token validation
and issuance extend Milestone 7's hash lookup, SecureRandom 256-bit entropy, expiration,
revocation, generated-state and canonical file checks. Existing generic links remain unchanged.
New guest links are omitted from generic owner share listings and must be revoked through
the nested guest route. Expired/revoked/deleted/malformed shares return uniform 404.

## CSV contract

Multipart POST /import with form-data key `file`, UTF-8 CSV, optional BOM, exact header/order:

```csv
guestName,email,phoneNumber,householdName,invitedSeats
"Rahul, Sharma",rahul@example.test,+919876543210,Sharma family,2
Riya Sharma,,,Sharma family,1
```

Apache Commons CSV 1.14.1 is the only new dependency. It implements RFC4180 quoting, commas,
escaped quotes and line endings; see the [official parser documentation](https://commons.apache.org/proper/commons-csv/apidocs/org/apache/commons/csv/CSVParser.html).
Do not hand-split fields on commas. Maximum file 2 MiB, 1,000 data records; multipart envelope
max 3 MiB. UTF-8 decoding is strict. Empty/missing/duplicate/wrong headers, malformed fields,
invalid contacts/counts and empty files are rejected. Blank seats default to 1. Successful
response: `{"imported":2}`. Parsing/validation errors give 400 with a line reference when
available; parser line refers to the current/end physical line for multi-line records.

Import is all-or-nothing: every row is validated before persistence; the transaction rolls
back on any error. Exact normalized tuples (case-folded name, normalized email, phone,
household, seats) matching another row or an active existing guest return 409 with a row/line
reference and require manual review. Nothing is silently skipped, merged or overwritten.
Changed seats/household/contact produce a different tuple and may be a distinct guest; there
is no external import ID or inferred real-world identity. Re-importing the exact same CSV
therefore produces review-required 409 rather than new rows. If two legitimate guests have
identical tuples, add them individually after review. No communications are sent.

Export is an owner-only UTF-8 RFC4180 CSV report including contacts, seats, current status
and attendingCount. It has a fixed attachment filename and private no-store cache headers.
It is not the import template (it contains additional report columns). Spreadsheet formula
prefixes =,+,-,@ and leading whitespace/control characters receive an apostrophe; quoting
alone is not considered formula protection. This may display an apostrophe in other tools.

## Security/operations and limits

All personalized responses use private,no-store, no-referrer, nosniff. Guest RSVP bodies inherit
the existing 8 KiB cap and 20/minute per-IP/per-hashed-token-path submission limits; guest
views/files use existing per-IP public share throttling. These are bounded single-instance
limits, not distributed protection. Proxy trust, HTTPS, secret management, contact verification,
and existing Milestone 6 deployment prerequisites remain. Redact `/api/v1/public/guests/*`
in reverse proxy/access/APM/analytics logs and never log link-issuance response bodies, guest
rosters, import contents, or contacts. DTO toString methods redact contact-bearing inputs.

Guest links are transferable bearer capabilities: anyone holding one may view the intended
salutation and change that guest's RSVP. They do not verify real identity. Owner issuance and
manual sending are supported; email/SMS/WhatsApp delivery, verified guest identity, guest
activity tracking, and frontend are not implemented. Adopt PII retention, backup access,
consent and erasure procedures before production; soft deletion is not physical erasure.

## Changed files

New production package `guest/`:
- InvitationGuest.java: guest profile, soft deletion, timestamps and @Version.
- InvitationGuestRepository.java: database filtering, pagination and aggregate totals.
- GuestDtos.java: validation, private/public DTO separation and safe public RSVP payload.
- GuestService.java: scoped CRUD, version checks, CSV validation/export and guest metadata.
- GuestController.java: owner guest/import/export/summary/link routes.
- PublicGuestController.java: personalized metadata, scoped file streaming and RSVP routes.

Other changes:
- pom.xml: Commons CSV dependency.
- db/manual/V010__invitation_guests.sql: guest table, indexes, checks and nullable share/RSVP references.
- sharing/InvitationShareLink.java: nullable guest scope.
- sharing/InvitationShareLinkRepository.java: separate generic/guest active-link limits.
- sharing/InvitationShareService.java: shared issuance/validation, scope separation, personalized files/revocation.
- rsvp/InvitationRsvp.java: canonical guest reference and current-response update.
- rsvp/InvitationRsvpRepository.java: unique guest lookup and summary deletion semantics.
- rsvp/RsvpService.java: personalized response update reusing RSVP settings/count validation.
- auth/SecurityConfiguration.java: only explicit guest public route shapes permitted.
- auth/AuthRequestFilter.java: personalized headers, body cap and throttling.
- auth/ApiExceptionHandler.java: 409 for optimistic as well as pessimistic write conflicts.
- application.properties: multipart upload limits.
- AuthenticationAuthorizationTests.java: guest/CSV/security/concurrency cases, multipart helper and fixture cleanup.
- GUEST_MANAGEMENT.md: this deployment/API/change report.

## Verification

Run `./mvnw.cmd -B test` after applying V006–V010. The project already relies on local MySQL;
new tests use the same conventions, temporary storage, real JWT security filters and existing
rendering regression tests. CSV/guest fixtures are cleaned, with auto-increment sequences advancing.
The earlier full run passed 45 tests; the final run adds concurrent guest RSVP and edge checks.
See target/milestone9-final.log for the final result. Initial multipart test-helper and application
context failures were not treated as success; a fresh stable-source full run resolved those.

Final executed result: `./mvnw.cmd -B test` -> BUILD SUCCESS, 46 tests, 0 failures, 0 errors,
0 skipped. Production/test sources compiled and JPA startup validation passed in this run.

Automated scenarios cover owner CRUD/version, cross-customer/nested ownership, search/status
and totals, CSV atomicity/duplicates/limits/malformed rows/formula safety, personalized public
view/files, denied guest-token owner access, generic/personalized token isolation, canonical
resubmission, count bounds, JSON guestId spoofing, expiry/revocation/deletion, and concurrent
updates. Existing creation/regeneration, auth, anonymous RSVP idempotency, previews, downloads
and generic sharing remain in the suite. Postman desktop and load/penetration tests were NOT RUN.
Manual HTTP flows are represented by MockMvc with the real security filter chain.

Suggested manual flow: sign in A/B, POST guest as A, import CSV, list/summary/export as A,
issue guest link, open it without JWT, enable RSVP settings as A, POST ATTENDING/2 twice,
verify one accepted guest/two attendees, change to DECLINED/0 and verify zero attendees,
try all management routes as B (404), revoke as A and retry public view/RSVP (404), then
verify the original generic link and authenticated downloads still work.
