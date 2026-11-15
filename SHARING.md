# Milestone 7: secure invitation sharing

Milestone 6 prerequisite verification: all nine AuthenticationAuthorizationTests passed before
public routes were enabled. Existing bearer/customer ownership, reserved admin policy, and
canonical storage confinement are preserved. No renderer or generated files were moved.

## Migration

Apply `src/main/resources/db/manual/V007__invitation_share_links.sql` after V006 and before
starting this release. It was applied to the local development MySQL database. The additive
table stores only a unique SHA-256 token hash, invitation/creator references, and UTC creation,
expiry and revocation timestamps. Foreign keys restrict deletion; revoke/delete share rows
explicitly before deleting referenced accounts/invitations. Existing business tables are unchanged.
The project retains manual versioned migrations and `ddl-auto=validate`; no automatic schema updates.

## Postman contracts

Use `http://localhost:8080` and an owner's `Authorization: Bearer <accessToken>`:

- `POST /api/v1/invitations/1/share-links` with JSON `{}` or no body creates a non-expiring link.
  Optional body: `{"expiresAt":"2026-12-31T23:59:59Z"}`. Provided expiry must be in the future,
  at most 365 days away. Returns 201: `{id,shareUrl,token,expiresAt}`. Save the token now;
  it cannot be recovered. The relative shareUrl is a JSON API URL, not an HTML guest page.
- `GET /api/v1/invitations/1/share-links` returns metadata records containing only
  id, createdAt, expiresAt, revokedAt, including historical links. Tokens and hashes are excluded.
- `DELETE /api/v1/invitations/1/share-links/2` returns 204; repeated revocation also returns 204.
  Unknown link IDs return 404; parent invitation ownership is always checked first.

Without Authorization headers, use the returned shareUrl:

- `GET /api/v1/public/invitations/<token>` returns brideName, groomName, weddingDate, venue,
  city, imageUrl and pdfUrl. No customer/account/invitation IDs, phone, email or file paths.
- Append `/image` or `/pdf` to stream the current generated artifact, using fixed safe filenames.
- Unknown, malformed, expired, revoked, nongenerated and unavailable artifacts return 404.
  All inaccessible public shares use the same `Shared invitation not found` detail.

PNG/PDF URLs are null if unavailable; metadata is unavailable if neither artifact exists.
Creation requires a GENERATED invitation with both nonempty, safe files. Guests see later
successful owner edits under the same invitation. Sharing intentionally discloses the wedding
details above to everyone holding the link. Revoke it to stop future requests; responses already
in flight or files already downloaded cannot be recalled.

Tokens contain 32 SecureRandom bytes encoded as 43 URL-safe unpadded characters. Only SHA-256
hashes are stored. Creation checks collisions with at most three candidate attempts; the database
unique constraint is the final safeguard, returning generic 409 on a racing collision. An owner
row lock serializes creation/revocation and enforces at most 10 active links per invitation.
Expired and revoked links do not consume this limit. Listing includes historical metadata and
currently has no pagination; consider retention/pagination as usage grows.

Ordinary management routes still require CUSTOMER bearer authentication and scoped queries;
share tokens cannot authorize edits, creation, downloads through protected routes, or management.
Anonymous access is permitted only for the three guest GET route shapes. Public responses have
private, no-store caching, no-referrer and nosniff headers. StoredInvitationFiles reuses the same
canonical path/nonempty-file checks as protected downloads. No large PDF buffering is added.

## Operational requirements

The existing bounded single-instance IP limiter also protects guest routes (20 requests/minute
per remote IP, separate from auth buckets, 429/Retry-After on exhaustion). Configure distributed
edge throttling and trusted proxy IP handling before production; a shared proxy IP can aggregate
guests. Existing TLS, secret management and verified account-linking requirements still apply.

Tokens are bearer secrets in URLs. App service/audit errors do not include tokens; response DTO
toString is redacted. Configure reverse-proxy/container access logs, APM, tracing and analytics
to redact the entire `/api/v1/public/invitations/*` path or disable capture for these routes.
Do not log creation response bodies. Default application SQL logging remains disabled. Avoid
third-party scripts/assets on any future guest page; HTTPS is required outside local development.
Guest UI, RSVP, tracking, QR codes and messaging integrations are not implemented.

## Verification and file inventory

Run `./mvnw.cmd -B test` with the existing database/local configuration and V006/V007 applied.
Sharing lifecycle/expiry tests extend the existing real-JWT full-security-filter two-customer
integration suite. They verify hash-only storage, ownership on create/list/revoke, anonymous
denial on management creation, public metadata/files, secrecy/cache/referrer headers, missing
files, malformed/unknown/expired/revoked shares, idempotent revocation and share-token rejection
as an authentication token. All previous regression tests remain enabled. Postman desktop was
not driven; the HTTP contracts above are exercised with MockMvc.

Created:
- `sharing/InvitationShareLink.java`: JPA share entity.
- `sharing/InvitationShareLinkRepository.java`: hash lookup, metadata queries and active count.
- `sharing/ShareDtos.java`: create, one-time token, metadata and minimal guest records.
- `sharing/InvitationShareService.java`: ownership, random tokens, expiry/limits and revocation.
- `sharing/InvitationShareController.java`: owner management routes.
- `sharing/PublicInvitationController.java`: public metadata and Resource downloads.
- `invitation/StoredInvitationFiles.java`: shared canonical confinement validation.
- `db/manual/V007__invitation_share_links.sql`: additive schema/indexes/constraints.
- `SHARING.md`: contracts, policies, migration and deployment requirements.

Modified:
- `invitation/InvitationService.java`: delegates existing file check to reusable validator.
- `auth/SecurityConfiguration.java`: permits only exact guest GET route shapes.
- `auth/AuthRequestFilter.java`: share response headers and public IP throttling.
- `auth/AuthenticationAuthorizationTests.java`: sharing scenarios and share fixture cleanup.
