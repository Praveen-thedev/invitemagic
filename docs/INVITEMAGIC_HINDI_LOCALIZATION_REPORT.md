# English and Hindi localization

## Implementation

The React application stores the app language in a browser preference and sends it as `Accept-Language`. English is the default. Changing language updates the document language and title and keeps the Create Invitation form mounted. The card language has a separate selector in Create Invitation and the template preview. Going from a template preview to the create form carries the chosen card language. Signed-out users still sign in before opening protected screens.

The React message catalog covers the landing page, navigation, authentication, account, dashboard, invitation list/detail/create/edit, template catalog/detail, guest management and CSV, share links, public invitation and guest views, RSVP management and public replies, and loading/error states. Template and status labels use localized display copy while preserving the underlying IDs. The repository contains clipboard/link sharing and CSV import/export workflows. It has no email, SMS, push, or queued notification sender.

`POST /api/v1/invitations` accepts optional `language` with exact values `en` or `hi`. Omission and explicit null use the optional-field default `en`. Blank and unsupported values return the existing 400 Problem Detail shape. Flyway V003 adds a checked, non-null invitation column with the English default. Existing event relationships and PNG/PDF references are retained. An event can have invitation rows in both languages. The create endpoint still creates the event from the submitted wedding details, as it did before this change.

Generation loads the stored language in its transactional snapshot before rendering and keeps it for retries and edits. The original English fingerprint remains valid for saved operations and Hindi has a distinct fingerprint. Download routes serve the stored files. Neither app locale nor an `Accept-Language` change regenerates them.

Royal Gold is the only installed rendering asset. The previously absent Royal Maroon and Floral Pastel assets remain unavailable through the catalog. Royal Gold uses English or Hindi fixed wording with the original design and date-only semantics. Generated English cards retain the existing ISO date format. Hindi cards use Hindi month names. Java TextLayout shapes Devanagari and exports vector outlines into the SVG before Batik rasterizes it. The bundled Noto Sans Devanagari v2.007 TTF is distributed with its OFL license. The renderer escapes dynamic XML text and uses the generated PNG as the image for the PDF. The catalog sample cache includes language and the SVG digest. [Noto Devanagari release](https://github.com/notofonts/devanagari/releases/tag/NotoSansDevanagari-v2.007)

### Entry points

| Area | Repository entry points |
| --- | --- |
| App language and UI | `frontend/src/app/App.tsx`, `frontend/src/i18n/`, `frontend/src/api/client.ts`, `frontend/src/components/UI.tsx`, and `frontend/src/features/` |
| Create and validation | `InvitationForm`, `InvitationController`, `CreateInvitationRequest`, `ApiExceptionHandler`, `CustomerMessages`, and Spring English/Hindi bundles |
| Persistence and retries | `Invitation`, `V003__invitation_language.sql`, `GenerationRequest`, `GenerationTransactions`, and `InvitationGenerationService` |
| Catalog, preview and rendering | `TemplateService`, `TemplateController`, `TemplatePreviewService`, `SvgTemplateRenderer`, `ShapedCardText`, and `InvitationRenderer` |
| Edits, downloads and shares | `InvitationEditingService`, `InvitationService`, and `InvitationShareService` |
| Spring-hosted UI | `npm run build:backend` republishes the compiled frontend under `src/main/resources/static/` |

## Acceptance evidence

All database writes used isolated schemas on a new, identity-guarded MySQL 8.4.11 process bound to `127.0.0.1:13309`. Fixture assets and the browser workspace were under `target/`. No persistent environment was migrated.

| Check | Result |
| --- | --- |
| Fresh V001 through V003, migration checksums and repeat migrate | Passed on the disposable MySQL instance. |
| Existing schema upgrades, historical rows and defaults | Passed. Flyway adoption and migration tests preserved legacy references and verified `en`. Storage regression tests exercised legacy PNG/PDF reads. The migration used synthetic data. |
| Original creation payload, explicit null, invalid and blank language, Unicode persistence, retry and key conflict | Passed in Java integration tests. |
| English UI with Hindi cards and Hindi UI with English cards | Passed in Vitest. The Chromium test generated both cards through the real backend. PNG and PDF bytes stayed identical for each card when the requested app locale changed. |
| UI preference survives reload and localized validation preserves form details | Passed in Chromium. Validation changed to Hindi without losing entered text or the selected card language. A reload kept Hindi, including when Spring served the compiled SPA. |
| Headless previews, PNGs and PDF pages | Passed locally on Windows with Temurin 25 in headless mode. Inspected both language versions, including `श्री`, `प्रिया`, `क्षेत्र`, long mixed-script names and venue lines, ampersands, and angle brackets. No missing glyphs or clipping were visible in the reviewed fixtures. Java tests compared PDF embedded image pixels with PNG for both languages. Fixture examples are in `target/hindi-visual/`. |
| Customer-facing routes and messages at desktop and mobile sizes | Passed. Chromium covered 16 routes in both languages at 360 and 1280 px. The Create Invitation screenshots were also inspected. Two real-backend Playwright tests and one Spring-hosted Playwright test passed. |
| Message coverage | Passed. 314 frontend entries had both translations and matching interpolation parameters. English and Hindi server bundles each contained the same 81 keys. |
| Frontend lint, TypeScript and Vite build | Passed. The Spring-hosted bundle was rebuilt with the repository's publishing script. |
| Frontend unit and component tests | Passed, 29 total. |
| Maven `verify` | Passed, 118 total, 116 passed, 0 failures/errors, 2 skipped because Windows denied symlink creation. The skipped cases were `ReliableGenerationTests.symlinkedOutputCannotBePublished` and `LocalAssetStoreTests.symlinkEscapeIsRejected`. |
| Docker or hosted verification | Not run. Docker was unavailable on this host and GitHub checks were outside this local run. Headless Windows results do not establish Linux/container font and layout behavior. |

Apply V003 through the reviewed Flyway release procedure before running this application version against an existing database. Leave created asset files in place. [Deployment runbook](INVITEMAGIC_DEPLOYMENT_RUNBOOK.md)
