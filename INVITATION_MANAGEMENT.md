# Invitation management

Milestone 6 now requires bearer authentication and scopes listing, details, creation, editing,
and downloads to the account's Customer. Pagination is independent of authorization.
See [AUTHENTICATION.md](AUTHENTICATION.md) for registration, login, migration/setup,
legacy-account linking restrictions, and remaining deployment requirements.

## Postman examples

Use `Authorization: Bearer <accessToken>` for every invitation request below.

- `GET http://localhost:8080/api/v1/invitations` — page 0, size 10, ID descending.
- `GET http://localhost:8080/api/v1/invitations?page=0&size=10&sort=id,desc`
- `GET http://localhost:8080/api/v1/invitations/1`

Detail response (example values):

```json
{
  "id": 1,
  "eventId": 1,
  "templateCode": "ROYAL_GOLD",
  "templateName": "Royal Gold",
  "status": "GENERATED",
  "imageUrl": "/api/v1/invitations/1/image",
  "pdfUrl": "/api/v1/invitations/1/pdf",
  "createdAt": "2026-11-14T10:00:00"
}
```

Listing returns a Spring Data page with `content` containing these objects and pagination
metadata including `number`, `size`, `totalElements`, and `totalPages`. File URLs are null
when their stored paths are null or blank. `createdAt` reflects the existing database value.
Internal paths and customer information are omitted.

Pages start at zero; size must be 1–100. Sort properties are restricted to `id`, `createdAt`,
and `status`, with optional `asc` or `desc`. Multiple `sort` parameters are supported.
An ID descending tie breaker is appended when sorting by other properties.
Invalid pagination/sort inputs return 400; missing details return 404.

Existing `POST /api/v1/invitations`, `GET /api/v1/invitations/{id}/image`, and
`GET /api/v1/invitations/{id}/pdf` remain unchanged.

Read queries fetch only the event and template relationships using entity graphs; the
event's customer remains lazy. Pagination is over to-one joins, with the standard JPA count
query. DTO mapping runs inside a read-only transaction; open-in-view is not required.

Run `./mvnw.cmd test` to include the existing application context test, which requires the
configured MySQL database. Run `./mvnw.cmd -Dtest=InvitationManagementTests test` for the
isolated service and HTTP contract tests, which do not require MySQL.
