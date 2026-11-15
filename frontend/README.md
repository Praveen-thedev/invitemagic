# InviteMagic customer frontend — Milestone 10

React + strict TypeScript + Vite + React Router + TanStack Query. Native fetch handles HTTP;
there is one CSS design system and no external fonts, analytics, UI kits or image CDN. Tested
with Node 24.19.0/npm 11.17.0 on Windows. Exact dependency versions are recorded in the lockfile.

The previous vanilla static prototype is preserved in `legacy/` as migration reference only.
The React build replaces its existing `src/main/resources/static/index.html`, `app.js`, and
`app.css` files. There is one primary production app on the Spring Boot origin, not a second
public prototype. Original hash links (#catalog, #preview/CODE, #create/CODE, #invitations,
#guests/ID, #login) redirect to the corresponding new SPA routes. Root package.json/lock were
left unchanged. See [the inspected API inventory](../FRONTEND_API_INVENTORY.md).

## Local development

From the project root, start Spring Boot using the existing local configuration:

```powershell
.\mvnw.cmd spring-boot:run
```

In a second terminal:

```powershell
cd frontend
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:5173. The default backend target is http://localhost:8080. To change it,
copy `.env.example` to `.env.local` and set `VITE_API_BASE_URL` to the backend origin (no API
path suffix). Restart Vite after changing environment settings. Never put JWT signing keys,
database credentials, or other secrets in VITE variables: they are public build configuration.
Use `npm` rather than `npm.cmd` on Linux/macOS; npm.cmd avoids the local PowerShell script policy.

The Vite `/api` proxy keeps browser requests same-origin. For the exact local frontend origins
on ports 5173/4173, the development proxy forwards Origin as the configured backend origin.
Arbitrary origins are not rewritten. Backend CORS and CSRF/auth configuration remain intact;
no wildcard CORS or cookie/session authentication was added. Do not expose the development
proxy to untrusted networks. `npm.cmd run preview` serves the built bundle on 4173 and inherits
the same API proxy; Spring Boot hosting below is the production deployment path.

## Build and run on the Spring Boot origin

```powershell
cd frontend
npm.cmd ci
npm.cmd run build:backend
cd ..
.\mvnw.cmd package
java -jar target/invitemagic-0.0.1-SNAPSHOT.jar
```

Open http://localhost:8080. Stop a previous server on that port yourself before starting a
second one. `build:backend` type-checks and builds with a deliberately empty API base URL,
regardless of development env files, then copies only the three known build artifacts into
Spring resources. Original prototype files are preserved once in `frontend/legacy`. Generated
static assets are committed/deployed with the backend; edit frontend/src, not the generated JS.
There is no Maven Node-install plugin or production Node runtime requirement. Rebuild/publish
before packaging after frontend changes. `npm.cmd run build` creates frontend/dist only; for
an external SPA host provide an explicit production API origin and a reviewed narrow CORS
policy at deployment, or use a same-origin API reverse proxy. Configure SPA document fallback
only for UI paths, never for `/api/**`.

No database migration or business entity/service change was introduced by this milestone.
Existing database settings and signing key are still required. The local gitignored credential
file is not part of the frontend bundle or application JAR.

## Route map

| Route | Journey |
| --- | --- |
| / | Ivory/gold landing and collection CTA |
| /templates | Actual active catalog, category filters, preview/fallback states |
| /templates/:code | Design preview and personalization CTA |
| /register | Actual login/displayName/phoneNumber/password registration contract |
| /login | Bearer login, preserved protected-route destination |
| /dashboard | Own invitation total/recent cards, latest invitation guest/RSVP overview |
| /invitations | Server-paginated own invitations, clearly labeled search within the current page |
| /invitations/new | Wedding details/design selection and real generation |
| /invitations/:id | Authorized blob preview/downloads, generic sharing management |
| /invitations/:id/edit | Explicit partial changes and real edit/regeneration |
| /invitations/:id/guests | Search/filter/page, create/edit/remove, CSV, personalized issue/revoke |
| /invitations/:id/rsvps | Actual summary/table, explicit complete RSVP settings form |
| /account | Actual account id/displayName/role and logout |
| /i/:token | Public generic invitation, scoped files, create-only anonymous RSVP |
| /g/:token | Personal salutation/scoped files and canonical guest RSVP update |

Spring Boot forwards these UI document routes to index.html, and permits only their GET
documents/static entry files. API data access stays separately protected. The React route
guard is UX only; backend owner checks remain authoritative, verified by Java/browser tests.

## Actual API limitations reflected in the interface

- Invitation detail does not include wedding text: edit fields are intentionally empty and
  the page explains that blank fields preserve current values. Current image preview is shown.
- No GET RSVP settings exists. Apply settings requires an explicit open/closed choice and
  explains that this is a complete replacement; blank deadline removes it. Defaults are not
  presented as loaded current state.
- No list of old personalized links exists. Newly created link/ID is shown once, with a copy
  control and selectable text fallback. To revoke an older personal link, use its saved ID.
- No server-side invitation search exists. The invitation list labels its local filter
  “Search this page”; backend pagination totals remain the user's actual invitation count.
- Public metadata doesn't reveal current personal RSVP/host settings. The response selector
  is a new answer, not a claim about the previous answer. Backend enforces seats/deadlines.
- Some active database designs do not have working preview assets. Failures are visibly
  reported; catalog records are never invented or silently replaced with sample images.
- No automated sending: links are copied for manual delivery. No fake send-success UI.
- Server validation provides mostly generic detail strings, not field-error maps. Native
  labeled constraints provide client feedback; sanitized server messages remain inline alerts.

## Session, media and RSVP safety

JWTs live only in memory, never localStorage/sessionStorage/URLs/cookies. Reloading/closing the
tab requires re-login. The access-token lifetime timer and private HTTP 401 handler end the
session and cancel/clear query cache. There is no refresh-token or backend logout endpoint;
client logout does not revoke an already copied token. Login errors do not expire another
session merely because a public credential request returned 401. No password/token logging.

Protected images and downloads use authenticated fetch, checked API-origin URLs and Blob
object URLs. Preview URLs are revoked on cleanup; downloaded URLs are revoked shortly after
the click. Authorization is never embedded in a link or img src. Public views/files/replies
explicitly omit bearer headers, even if the same tab happens to have a customer session.
File response content type/filename are used and filenames are sanitized. Query caching is
memory-only; public token query data is removed after its observer unmounts.

Server-issued generic/personal links are mapped only from the recognized API URL shapes to
/i/:token and /g/:token. Tokens are not generated client-side. The page/API `no-referrer` policy
and no-store headers protect token-bound views; production edge/APM/access logs must additionally
redact both UI and API token paths. No analytics, third-party assets or raw HTML insertion.

Generic RSVP creates one UUID per form submission and freezes the attempted body for retries.
Repeated clicks after an uncertain request reuse the same Idempotency-Key and body. Starting
another response is an explicit confirmed action that creates a new key. This key/payload is
in memory only: reloading loses it, so a reload/new device can still submit another anonymous
record. Personalized RSVP uses the backend's one-current-response update semantics and sends
only response/attendeeCount. DECLINED/MAYBE send zero. UI doesn't deduplicate people by name.
Both forms surface backend closure, expiry, revocation, conflict and rate-limit errors.

Failed forms retain entered values; mutation buttons disable while pending and an immediate
ref guard prevents same-tick duplicate submission. Generic retry controls retain the attempted
payload deliberately. Contact/messages are React text, not HTML. Destructive remove/revoke
actions use native keyboard-accessible confirmation dialogs. Notifications use status/alert
roles. Labels, skip link, focus indicators, semantic forms/tables, and mobile overflow handling
are included. “Refresh guest list”/“Refresh responses” fetch changes made by guests in other tabs.

## Verification commands and results

```powershell
cd frontend
npm.cmd run build
npm.cmd run lint
npm.cmd test
npm.cmd audit
npx.cmd playwright install chromium
# Start a separate backend on 8081 (with the existing dev DB/key config), then:
npm.cmd run test:e2e
# With the published bundle hosted by Spring Boot on 8081:
npx.cmd playwright test --config playwright.production.config.ts
cd ..
.\mvnw.cmd test
```

E2E_BACKEND_URL can override the full-flow proxy target, default 127.0.0.1:8081; port 5173
must be free. The Playwright runner owns/stops its Vite server, never an existing user server.
The production smoke config targets backend 8081 directly. Tests require real MySQL and the
existing V006–V010 migrations; they do not create/alter database schemas.

Executed evidence (logs are local/ignored):
- build-check.log / publish-check.log: strict app/config/browser-test type-check and production build PASS.
- lint-check.log: ESLint PASS, zero errors/warnings.
- test-check.log: 25 Vitest tests PASS (forms, contracts, expiry, ownership UX, media, safe RSVP retries).
- e2e-check.log: real Chromium full journey PASS with real Spring Boot/MySQL, including register,
  login, templates, generate/edit, PNG/PDF downloads and inline PDF preview, guest create/edit/import/export, malformed CSV,
  generic/personal RSVP, replay counts, revocation, logout and customer-B denial. Mobile 360px
  landing/guest/public views have no document horizontal overflow; keyboard skip link is checked.
- production-check.log: real Chromium Spring Boot-hosted routes/assets/legacy hash redirect
  and protected API 401 smoke PASS.
- ../target/milestone10-verified-backend.log: all 48 backend tests PASS, zero failures/errors/skips.
- ../target/milestone10-package.log: production Spring Boot JAR packaging PASS (tests skipped
  for packaging only; the full 48-test run above was executed separately).
- audit-check.json: zero reported vulnerabilities after a tested development-tool minimatch override.

Screenshots are public landing desktop/mobile and actual catalog images in screenshots/.
There are no claims of every browser/assistive technology or every viewport having been tested.
Safari/Firefox, automated screen-reader audits, load tests and external penetration testing
were NOT RUN. Existing auth/RSVP/sharing security tests remain enabled, not replaced by UI mocks.
Initial browser/test failures were fixed (catalog-name assumption, memory-session full-navigation
test, fake-timer test flushing, old static implementation assertion) before the passing runs.

### Browser test fixtures

The real E2E flow registers synthetic `frontend-e2e-…@example.test` accounts with random
passwords and creates their invitations/guest/RSVP data in the configured development database.
Do not run it against production. The gitignored .e2e-fixture-accounts file tracks attempted
test logins (no passwords/tokens). Automatic approval review rejected the proposed database
cleanup helper because it would delete related records and included hardcoded IDs. That helper
was not created/executed; synthetic E2E data remains pending explicit cleanup approval.
No existing customer data was deleted. The normal Java integration suite cleans its own fixtures.

## Files changed

- frontend/package.json, package-lock.json: exact frontend/runtime/test/tool dependencies.
- frontend/tsconfig.json, vite.config.ts, eslint.config.js, index.html, .env.example: strict
  configuration, API proxy/redacted logger, privacy metadata and coherent entrypoint.
- frontend/src/api/client.ts, types/api.ts: inspected typed contracts, trusted fetch/media,
  errors, one-time link mapping and explicit authenticated/public request separation.
- frontend/src/auth/Session.tsx: memory session/expiry/cache lifecycle.
- frontend/src/app/App.tsx and main.tsx: layout/router/guards, legacy hash redirects, providers.
- frontend/src/components/UI.tsx: accessible form/status/pagination/media/download primitives.
- frontend/src/features/auth/AuthPages.tsx: registration/login/account.
- frontend/src/features/templates/Templates.tsx: real catalog and preview.
- frontend/src/features/invitations/InvitationPages.tsx: lifecycle, current-page search/dashboard.
- frontend/src/features/sharing/Sharing.tsx and PublicInvitation.tsx: owner/public sharing and RSVPs.
- frontend/src/features/guests/Guests.tsx: CRUD, CSV, versioned edits, personal links.
- frontend/src/features/rsvp/RsvpManagement.tsx: owner response table/summary/settings.
- frontend/src/styles/app.css: responsive ivory/gold/green design and keyboard/mobile styling.
- frontend/src/api/client.test.ts, src/test/flows.test.tsx, src/test/setup.ts: unit/component contracts.
- frontend/e2e/*.ts and playwright*.config.ts: real backend flows, production smoke and token-redacted reporter.
- frontend/scripts/build-backend.mjs, publish-backend.mjs: deterministic same-origin build/publish.
- frontend/legacy/*: preserved original prototype, not active application code.
- frontend/screenshots/* and README.md: browser evidence and this runbook.
- ../FRONTEND_API_INVENTORY.md: complete API table and confirmed backend gaps.
- ../src/main/resources/static/{index.html,app.js,app.css}: generated production React build.
- ../src/main/java/com/invitemagic/controller/HomeController.java: explicit SPA GET forwards.
- ../src/main/java/com/invitemagic/auth/SecurityConfiguration.java: public UI documents only;
  existing API authentication/ownership remains unchanged.
- ../src/main/java/com/invitemagic/auth/AuthRequestFilter.java: no-referrer for /i and /g documents.
- ../src/test/java/com/invitemagic/FrontendRoutingTests.java: new document/API-security regression.
- ../src/test/java/com/invitemagic/FrontendTests.java: retained existing public-asset/security test,
  replaced the obsolete “function catalog” implementation assertion with a JavaScript MIME check.
- ../.gitignore: frontend dependencies/build/cache/test/local env exclusions.

No business entities, API DTOs, renderers, invitation/guest/RSVP services, or migrations were changed.

## Suggested Milestone 11

Add owner-authorized read contracts for editable wedding details, RSVP settings and personal
link metadata, plus server-side invitation search. Then add verified account recovery/linking,
deployment-wide abuse controls, browser/a11y coverage and reviewed production hosting/CSP.
Do not add persistent browser JWT storage as a substitute for a reviewed session design.

