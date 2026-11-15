# Milestone 10: inspected API inventory (before frontend implementation)

All routes below exist in the current controllers. P = public, O = authenticated CUSTOMER
and backend ownership enforcement. Prefix `/api/v1`. Pagination is Spring Data Page
(`content`, `number`, `size`, `totalElements`, `totalPages`); errors use sanitized ProblemDetail
`detail`/`status` where available. Backend: port 8080, bearer JWT only, no refresh/session/logout
API, no configured cross-origin allowlist. Development will use a Vite proxy; security stays intact.

| Feature | Method | Actual route | Auth | Request DTO | Response DTO | Status |
|---|---|---|---|---|---|---|
| Registration | POST | /auth/register | P | RegisterRequest(login,password,displayName,phoneNumber) | ProfileResponse(id,displayName,role), 201 | exists |
| Login | POST | /auth/login | P | LoginRequest(login,password) | TokenResponse(accessToken,tokenType,expiresIn) | exists |
| Profile | GET | /me | O | none | ProfileResponse | exists |
| Templates | GET | /templates | P | none | TemplateResponse[](id,templateCode,templateName,category,previewUrl) | exists |
| Preview | GET | /templates/{code}/preview | P | none | image/png | exists |
| List | GET | /invitations or /me/invitations | O | page,size,sort | Page<InvitationDetailResponse> | exists |
| Generate | POST | /invitations | O | CreateInvitationRequest(brideName,groomName,weddingDate,venue,city,templateCode); optional legacy customer fields ignored | InvitationResponse(invitationId,status,pngUrl,pdfUrl), 201 | exists |
| Detail | GET | /invitations/{id} | O | none | InvitationDetailResponse(id,eventId,templateCode,templateName,status,imageUrl,pdfUrl,createdAt) | exists |
| Edit/regenerate | PATCH | /invitations/{id} | O | UpdateInvitationRequest: omitted wedding/template fields unchanged, null/blank rejected | InvitationDetailResponse | exists |
| Files | GET | /invitations/{id}/image or /pdf | O | none | PNG/PDF Resource, inline Content-Disposition | exists |
| Create link | POST | /invitations/{id}/share-links | O | CreateRequest(expiresAt optional) | Created(id,shareUrl,token,expiresAt), 201, token once | exists |
| List links | GET | /invitations/{id}/share-links | O | none | Metadata[](id,createdAt,expiresAt,revokedAt), no token | exists |
| Revoke | DELETE | /invitations/{id}/share-links/{linkId} | O | none | 204 | exists |
| Public invitation | GET | /public/invitations/{token} | P capability | none | Guest(brideName,groomName,weddingDate,venue,city,imageUrl,pdfUrl) | exists |
| Public files | GET | /public/invitations/{token}/image or /pdf | P capability | none | PNG/PDF | exists |
| Generic RSVP | POST | /public/shares/{token}/rsvps | P capability | Submit(guestName,response,attendeeCount,message); required Idempotency-Key UUID header | Acknowledgement(id), 201 | exists |
| RSVP list | GET | /invitations/{id}/rsvps | O | page,size,sort=createdAt,desc | Page<Owner(id,guestName,response,attendeeCount,message,createdAt,updatedAt)> | exists |
| RSVP totals | GET | /invitations/{id}/rsvps/summary | O | none | Summary(invitationId,totalResponses,attendingResponses,declinedResponses,maybeResponses,confirmedAttendees) | exists |
| RSVP settings | PATCH | /invitations/{id}/rsvp-settings | O | Settings(enabled,deadline nullable,maxPartySize), complete replacement | Settings | exists |
| Guests | POST | /invitations/{id}/guests | O | Create(guestName,email,phoneNumber,householdName,invitedSeats) | View, 201 | exists |
| Guest list | GET | /invitations/{id}/guests | O | page,size,status,search,sort | Page<View> | exists |
| Guest detail/edit/delete | GET/PATCH/DELETE | /invitations/{id}/guests/{guestId} | O | Patch: editable fields + required version; DELETE soft-deletes | View / 204 | exists |
| CSV import | POST | /invitations/{id}/guests/import | O | multipart file, UTF8, 2 MiB/1000 rows | ImportResult(imported), atomic, 400/409 line detail | exists |
| CSV export | GET | /invitations/{id}/guests/export | O | none | text/csv attachment | exists |
| Guest totals | GET | /invitations/{id}/guests/summary | O | none | Summary(totalGuests,pendingGuests,acceptedGuests,declinedGuests,maybeGuests,invitedSeats,confirmedAttendees) | exists |
| Personalized issue | POST | /invitations/{id}/guests/{guestId}/share-links | O | CreateRequest | Created, token once | exists |
| Personalized revoke | POST | /invitations/{id}/guests/{guestId}/share-links/{linkId}/revoke | O | none | 204 | exists |
| Personalized view | GET | /public/guests/{token}/invitation | P capability | none | PublicView(salutation,invitedSeats,invitation: Guest) | exists |
| Personalized files | GET | /public/guests/{token}/image or /pdf | P capability | none | PNG/PDF | exists |
| Personalized RSVP | POST | /public/guests/{token}/rsvp | P capability | Reply(response,attendeeCount), updates one canonical row | Acknowledgement, 200 | exists |

Guest View fields: id,guestName,email,phoneNumber,householdName,invitedSeats,status,attendingCount,
createdAt,updatedAt,version. RSVP enum ATTENDING/DECLINED/MAYBE; guest PENDING means no response.
Guest search/filter is supported; invitation server-side search is NOT implemented.

## Confirmed gaps and UI decisions

- The root package.json only installs TypeScript; a small vanilla static prototype exists in
  src/main/resources/static (catalog/login/create/invitations/basic guests). It has no frontend
  framework. Migrate the full app to React source in frontend/, preserve the original static
  source under frontend/legacy, and publish the React build through the same three static files.
  Support legacy hash links with route redirects. No second production entrypoint is needed.
- Invitation details do not expose editable wedding text. Edit page will explicitly apply only
  entered fields, retain omitted values, and show the current rendered preview. No invented autofill.
- No GET RSVP settings: UI will submit explicitly chosen complete settings, not label defaults as current.
- No list of personalized links: show newly issued one-time link/id and allow revocation by known link ID.
- No public RSVP settings/current personalized response: server errors govern closure/deadlines;
  do not pretend UI knows previous response/max-party settings. Personalized guest seats bound the form.
- No refresh tokens: memory-only JWT; expiry/logout/reload requires login, private query cache cleared.
- Existing server URLs point to JSON; transform only recognized server-returned public routes
  to SPA /i/:token and /g/:token, using the actual token from issuance. Do not generate share tokens.
- Anonymous RSVP retries reuse one UUID and unchanged payload. Changed data after a failed attempt
  requires an explicit new submission to avoid replaying a key with different data.

## Stages

1. Scaffold React/TypeScript/Vite, router, query client, memory session, proxy and typed API.
2. Registration/login/account and real template catalog/preview.
3. Invitation create/list/detail, partial edit/regenerate and authorized blob media/downloads.
4. Generic/personal sharing, guest CRUD/CSV, RSVP management/public forms and dashboard.
5. Strict type checking, lint, component/HTTP contract tests, browser smoke/E2E where possible,
   backend regression suite, responsive review and setup runbook. No backend authorization weakening.
