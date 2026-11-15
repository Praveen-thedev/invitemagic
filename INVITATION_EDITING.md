# Milestone 5: invitation editing and regeneration

## API contract

The existing create API performs generation synchronously. Editing follows that convention:
one PATCH edits the allowed fields and regenerates both assets. There is no separate regenerate endpoint.

Postman: `PATCH http://localhost:8080/api/v1/invitations/1`

Header: `Content-Type: application/json`

```json
{
  "brideName": "Ananya",
  "groomName": "Arjun",
  "weddingDate": "2027-02-15",
  "venue": "The Grand Palace",
  "city": "New Delhi",
  "templateCode": "ROYAL_GOLD"
}
```

Use an existing invitation ID. Dates use the entity's `LocalDate` format, strictly
`yyyy-MM-dd`, and a provided date must be today or later. An omitted date is retained even
if the original wedding date has passed. All six fields are optional individually; at least
one must be supplied. For example, `{"venue":"Updated Palace"}` changes only the venue.

Explicit nulls and blank strings are rejected for every field (including city); this API
does not support clearing fields. Names are limited to 150 characters, venue to 300, city
to 100, and template code to 100 uppercase letters/digits/underscores starting with a letter.
Unknown properties, including customerId, eventId, status, pngPath, and pdfPath, are rejected.
An empty body/object is rejected. Values are not silently trimmed.

The chosen template must be active in MySQL and have an available design in the renderer's
trusted mapping. The current checkout contains only `ROYAL_GOLD`'s SVG. Requesting other
active codes without their SVG resources returns 400. An omitted template keeps the current
template, which must still be active and available for regeneration.

Success: **200**, the same `InvitationDetailResponse` used by Milestone 4:

```json
{
  "id": 1,
  "eventId": 25,
  "templateCode": "ROYAL_GOLD",
  "templateName": "Royal Gold",
  "status": "GENERATED",
  "imageUrl": "/api/v1/invitations/1/image",
  "pdfUrl": "/api/v1/invitations/1/pdf",
  "createdAt": "2026-11-14T10:00:00"
}
```

IDs/names/timestamps above are illustrative. The invitation ID and creation timestamp are
preserved. The event ID changes because editing uses copy-on-write. The existing details
DTO is preserved; it does not include the wedding text fields. PNG/PDF URLs and media types
remain unchanged. No internal file paths or customer data are returned.

Errors from the PATCH workflow use `application/problem+json` with `status`, `title`,
and `detail` (plus standard problem fields). Examples:

| Status | Trigger | Example detail |
| --- | --- | --- |
| 400 | Invalid/blank/null/unknown input | Provide supported non-null fields with nonblank values, valid lengths, and a weddingDate in yyyy-MM-dd format on or after today |
| 400 | Unknown/inactive template | Invalid or inactive template: UNKNOWN |
| 400 | Missing mapped SVG design | Template design is unavailable: ROYAL_MAROON |
| 404 | Missing invitation | Invitation not found: 999 |
| 409 | Another edit published during rendering | Invitation changed during rendering; reload and retry |
| 409 | Row lock contention | Invitation is being updated; retry |
| 409 | Current status is not GENERATED | Only generated invitations can be edited |
| 500 | Rendering/storage/database failure | Regeneration could not be completed; reload invitation details before retrying |

For 409, reload details before retrying. No automatic generation retry occurs. After a 500,
reload details before retrying, particularly if a database connection failed during commit.

## Data ownership, transactions, and files

The schema permits multiple invitations per WeddingEvent. Every successful edit creates
a new event snapshot for this invitation using the same customer reference. Existing event
rows, customer data, and other invitations are never mutated or deleted. This also avoids a
race between counting event references and another invitation being attached to an event.
No new invitation row is created. Template-only edits also create an event snapshot.

1. A short read-only transaction captures the current invitation/event revision and validates
   the active template.
2. The unchanged renderer writes to a server-allocated unique version directory under
   `app.storage.location`. Rendering runs outside a database transaction. Both expected
   PNG/PDF paths must point to regular, nonempty files in that directory.
3. A short transaction locks the invitation row with PESSIMISTIC_WRITE/NOWAIT, compares
   its captured revision, revalidates the template, persists the new event, and switches both
   file paths and template together. Response mapping occurs inside that transaction.

Changed event IDs and unique immutable paths form the revision token; the full captured event
values, customer/template IDs, status, and old paths are also compared under the lock. Two
overlapping requests that read the same revision cannot both publish: one returns 409. This
works across application instances sharing MySQL/storage. A later request that starts after
the earlier commit can edit the new revision normally. This is overlapping-request conflict
detection; client-side stale-form protection via ETag/If-Match is not implemented.

Status stays GENERATED while an edit is staged, because the previous output remains usable.
A failed edit leaves the previous status, event/template metadata, and file pointers intact
on a confirmed rollback. PROCESSING/other states return 409. No new status values were added.

Before publication, failures remove only the new request's known files and version directory.
After publication begins, transaction completion cleans new assets only for confirmed rollback.
On an unknown commit outcome, assets are retained to avoid deleting files a committed row may
reference. Old assets are retained after successful publication so in-flight readers continue
to work. The original creation pipeline and its transaction boundaries are unchanged.

No schema changes, migration, new dependencies, or renderer algorithm changes are required.
The existing `ddl-auto=validate` setting remains unchanged. `SvgTemplateRenderer` only gained
an availability predicate using its existing trusted mapping.

## Verification and operational limitations

Run `./mvnw.cmd -B test`. Existing context/repository tests and new editing integration tests
require the configured MySQL database. Editing tests use temporary file storage and remove
their committed database fixtures afterward; database auto-increment sequences may advance.
One test exercises the actual ROYAL_GOLD SVG -> PNG -> PDF pipeline. Failure/concurrency tests
use a controlled renderer with real database transactions and HTTP/download endpoints.
The existing creation/catalog/preview/list/detail/download contracts are covered as regressions.

Milestone 6 now enforces bearer authentication and customer ownership on editing and all
other invitation operations, including both read and publication phases of regeneration.
See [AUTHENTICATION.md](AUTHENTICATION.md) for setup, migration, token contracts, legacy
linking restrictions, and remaining deployment requirements. Add the bearer token to PATCH requests.

Old versions and old event snapshots are deliberately retained. Retention/garbage collection
is recommended but not implemented. Process termination or an uncertain database commit can
leave unreferenced version directories; cleanup must reconcile database references, allow a
reader grace period, and never delete current assets. Cleanup failures are logged. Filesystem
durability against machine/power failure, request idempotency keys, background rendering,
and ETag stale-client protection are not implemented. Multiple instances must share the
configured storage. Administrative/direct database edits that bypass this workflow must
provide equivalent concurrency safeguards.

## Changed files

- `InvitationRepository.java`: short publication row-lock query, preserving existing methods.
- `InvitationService.java`: shares the existing DTO mapper within the invitation package.
- `SvgTemplateRenderer.java`: exposes availability of its existing mapped resource.
- `dto/UpdateInvitationRequest.java` (new): partial update validation and explicit-null/unknown-field rejection.
- `InvitationEditingController.java` (new): PATCH endpoint and controller-scoped problem responses.
- `InvitationEditingService.java` (new): staged rendering, copy-on-write events, revision checks, transactional publication/cleanup.
- `InvitationEditingTests.java` (new): editing, rollback, concurrency, shared events, real rendering, and regression tests.
- `INVITATION_EDITING.md` (new): endpoint contract, design, verification, and limitations.
