# Milestone 8: guest RSVP and attendance

## Design and migration

RSVP belongs to Invitation, not the copy-on-write WeddingEvent. Existing edit/regeneration
therefore preserves responses. No contact details are collected. No public response-list GET,
guest update-by-name, owner edit/delete, frontend, or verified identity features were added.

Apply `src/main/resources/db/manual/V008__invitation_rsvps.sql` after V006/V007 before startup.
It was applied to local MySQL. It creates only invitation_rsvp_settings and invitation_rsvps,
with indexes, restrictive foreign keys and count/enum/max-party-size checks. Existing invitation
rows are not modified. Absence of settings means disabled, no deadline, maximum 5. There is
no automatic enablement/backfill or schema auto-update. The existing manual migration approach
and ddl-auto=validate remain. Delete responses/settings explicitly before deleting invitations.
Production migration should be reviewed/applied by the deployment operator.

## Postman flow

Use `http://localhost:8080` locally. Sign in as owner A and obtain a Milestone 7 share token.

1. `PATCH /api/v1/invitations/1/rsvp-settings` with A's Bearer JWT and JSON:

```json
{"enabled":true,"deadline":"2027-01-31T18:29:59Z","maxPartySize":5}
```

Returns 200 and the settings DTO. This is a complete settings replacement: enabled and
maxPartySize are required; omitted or null deadline clears the deadline. Maximum is 1–20.
Deadline must include Z or an offset (Instant); local datetime is rejected. Past deadlines
are allowed to close submissions immediately. Disabling does not revoke shares or delete data.

2. Without a JWT, `POST /api/v1/public/shares/<share-token>/rsvps`:

```json
{"guestName":"Riya Sharma","response":"ATTENDING","attendeeCount":2,"message":"Looking forward to celebrating!"}
```

Returns 201 `{"id":123}` only. Name is trimmed, nonblank and at most 150 characters before
trimming. Message is optional, trimmed plain text, at most 1000 characters. No contact is
accepted/stored. ATTENDING requires 1..maxPartySize; DECLINED and MAYBE require zero. Unknown
response enums and impossible/missing counts return 400. Messages are data, never rendered
as HTML; JSON is served with the JSON media type and nosniff. Future HTML clients must escape
all guest values rather than assigning them as raw HTML.

3. With owner JWT, `GET /api/v1/invitations/1/rsvps?page=0&size=20&sort=createdAt,desc` returns
a Spring Data page of id, guestName, response, attendeeCount, message, createdAt, updatedAt.
Size is 1–100; order is always createdAt descending then id descending. Only createdAt,desc
or id,desc sort requests are accepted (both use the same timestamp/ID deterministic order).

4. `GET /api/v1/invitations/1/rsvps/summary` returns:

```json
{"invitationId":1,"totalResponses":2,"attendingResponses":1,"declinedResponses":1,"maybeResponses":0,"confirmedAttendees":2}
```

Submit a DECLINED/0 record to obtain this two-response example. The database groups responses
in one query; confirmedAttendees sums only ATTENDING counts. These are submitted estimates,
not verified guest identities or a census.

5. Repeat owner list/summary/settings as B: 404. Without authentication: 401. Revoke/expire the
share and POST again: 404. Existing RSVP records remain available to A. Regenerate the same
invitation and verify the summary is unchanged. Closing RSVP settings gives POST 409 while
otherwise-valid guest invitation viewing still works.

## Security and repeat policy

The existing share validator is reused, including GENERATED state and available artifact checks.
RSVP submission locks the invitation, refreshes the share under a database lock, and rechecks
revocation/expiry. Settings reads use a current locking read, preventing stale repeatable-read
snapshots after closure. Owner settings, revocation and edit publication use the same parent
lock order. Public create never trusts an invitation ID supplied by the client. All owner
reads first perform the existing principal/customer-scoped lookup. There is no admin bypass.

Only POST /api/v1/public/shares/*/rsvps is newly public. Token failures use the existing uniform
404 convention. Disabled/deadline-passed returns 409; validation returns 400; size limit 413;
rate limit 429 with Retry-After. Public GET access to RSVP records remains denied.

The existing limiter now applies separate bounded buckets of 20 attempts per IP and 20 per
hashed token path per minute to RSVP POSTs; attempts count even on validation failure. Request
bodies are capped at 8192 bytes even without Content-Length. Cache-Control is private,no-store,
Referrer-Policy no-referrer and X-Content-Type-Options nosniff. The server never logs token paths
or guest DTO contents; configure proxy/access/APM logs to redact `/api/v1/public/shares/*` too.

RSVP POST now requires `Idempotency-Key: <UUID>`. Generate a UUID once when a guest begins a
submission and reuse it on double-clicks/retries. Identical normalized payloads with the same
key return the original 201 acknowledgement/ID without inserting a row; changed payloads with
the same key return 409. Missing/invalid keys return 400. A new guest/submission must use a new
key. Apply V009__rsvp_idempotency.sql once after V008 (applied locally). It adds a nullable hash
column and a unique invitation/key index. Historical data is retained without guessed merges.
Keys are hashed, scoped to invitation, never returned in owner lists, and checked under the
existing invitation lock with a current locking read, backed by database uniqueness. Valid
share checks still apply to every retry, including expiry/revocation. A matching retry may
acknowledge an earlier saved response after RSVP closes; it never creates a new response.

In Postman add header `Idempotency-Key: 97ac712f-b8c9-4d74-bac9-d30bbd7ece55` and keep it
unchanged when pressing Send again. Change it only for a new submission. A future frontend
should use `crypto.randomUUID()` once per submission, persist it through network retries,
and disable Send while pending. No frontend currently exists in this project.

Simultaneous writes may return 409 while the parent invitation is locked; retry with the
same key. The server returns the saved acknowledgement once the first transaction commits.
New/modified implementation files for this fix: V009__rsvp_idempotency.sql,
InvitationRsvp.java, InvitationRsvpRepository.java, RsvpController.java, RsvpService.java,
ApiExceptionHandler.java, AuthenticationAuthorizationTests.java and this document.

Names are never deduplication/identity keys. Different keys may create separate rows with
identical names/data. This prevents accidental retries, not deliberate repeated registration
or distributed spam, and does not prove guest identity. Existing duplicate rows were not removed.
Use distributed edge throttling and verified per-guest capabilities/receipts in a later
milestone. Behind proxies, configure trusted client IP handling. Single-instance
buckets reset on restart and can affect multiple guests behind a shared address.

Guest data is private to the owner. Before public deployment define retention/export/deletion
policies, distribute appropriate privacy notices, and continue Milestone 6/7 TLS, account
verification, key management and token-log-redaction requirements.

## File changes and checks

New `rsvp/` production files:
- RsvpResponse.java: ATTENDING/DECLINED/MAYBE enum.
- InvitationRsvp.java: create-only JPA response entity and server timestamps.
- RsvpSettings.java: opt-in per-invitation settings entity.
- InvitationRsvpRepository.java: paginated responses and grouped summary projection.
- RsvpSettingsRepository.java: current locked settings read.
- RsvpDtos.java: validated request, settings, acknowledgement, owner and summary records.
- RsvpService.java: shared validation, scoped ownership, count/deadline rules and aggregation.
- RsvpController.java: public submission and protected list/summary/settings endpoints.

Other created files: V008__invitation_rsvps.sql and RSVP.md.
Modified: InvitationShareService.java (reusable locked RSVP validation), SecurityConfiguration.java
(exact public POST), AuthRequestFilter.java (bounded body and RSVP rate limits),
AuthenticationAuthorizationTests.java (real JWT/SQL HTTP RSVP scenarios and fixture cleanup),
AuthRequestFilterTests.java (body/rate enforcement).

Tests require the existing MySQL database with V006–V008 applied. Run `./mvnw.cmd -B test`.
Integration scenarios cover enabled/disabled, malformed/expired/revoked shares, deadline,
invalid counts/names/messages, owner pagination, cross-customer denial, grouped summary,
script text as JSON data and preservation after actual regeneration. Existing authentication,
sharing, preview, rendering and download regression tests remain enabled. Separate filter
tests cover rapid submissions and oversized bodies. Postman desktop was not driven.

Verification in this workspace: full `mvnw.cmd -B test` completed successfully with 38 tests,
0 failures/errors/skips. After adding the focused body/rate test, `mvnw.cmd -B
-Dtest=AuthRequestFilterTests test` compiled all sources/tests and passed both filter tests.
The final focused test was not followed by another complete suite run; production code was
unchanged after the successful full run. Logs: target/milestone8-final-test.log and
target/milestone8-filter-test.log.
