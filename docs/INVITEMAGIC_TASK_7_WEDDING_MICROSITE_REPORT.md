# InviteMagic Task 7 · Smart Wedding Microsite

## Baseline

The implementation is on `feat/wedding-microsite` at `4c39eac`, the merge of Task 6. Task 5 merged at `9204776`. The prior local reports document successful MySQL, React, native media and Chromium verification. The hosted PR checks were inaccessible from this session, and the Windows environment does not have Docker. The five Task 6 families are available as website themes. Theme version 1 uses their palettes and decorative conventions and the existing OFL Lora and Noto Sans Devanagari font files. [Task 6 report](INVITEMAGIC_TASK_6_PREMIUM_TEMPLATE_COLLECTION_REPORT.md) · [Font and artwork inventory](../src/main/resources/cinematic/LICENSES.md)

The implementation uses Java 25, Spring Boot 4.1.2, Flyway 12.4.0, MySQL 8.4 and React 19.3.1. The Spring bundle and the separate Vite frontend both use the existing API connection. The owner opens **Wedding Website** beside **Overview** and **Cinematic Studio**. Guests use `/w/{slug}` in a layout without account navigation.

## Drafts and publication

V008 adds the owner-scoped `wedding_microsites` row and immutable `wedding_microsite_publications` rows. It adds no public sites for existing invitations. A composite foreign key keeps the active publication on its own invitation. Slugs are unique lowercase ASCII and become fixed on first publication. Unpublishing clears the active pointer and retains the slug reservation. The V001–V007 migrations retain their original bytes. [V008 migration](../src/main/resources/db/migration/V008__wedding_microsites.sql)

The owner explicitly saves and previews a versioned draft. The default draft has every disclosure off. Saving preserves the live publication. Edits persist while moving between tabs in the same authenticated session, and the browser warns before unloading unsaved edits. A full reload follows the existing sign-in flow and returns to the same website tab with the saved draft. The editor displays publication time and media readiness. The publish action requires a preview and explicit approval of the names, date and selected sections and files.

Publishing verifies the chosen files before taking write locks, then locks the invitation, current wedding and any approved card version. This respects the ceremony and invitation copy-on-write order. The preview fingerprint includes the draft revision, wedding and schedule revision, approved DTO, card version and video digest. Source changes invalidate approval. The transaction stores a bounded, normalized display snapshot and advances the pointer atomically. UUID idempotency keys replay the original publication response without reopening a revoked site. Reusing a key with a different payload or applying a stale revision returns 409. Publishing does not render files or create charges.

## Privacy, delivery and RSVP

Only the approved display snapshot and an opaque publication revision reach anonymous users. Names, date, main venue, ceremony choices, venue details, directions, text, video and card are independently selected in the editor. Approving a file includes all details visible in that file. The public DTO excludes guest records, phone numbers, email addresses, render inputs, private URL paths and storage references. Maps are parsed absolute HTTPS links without credentials or control characters. Guests open them directly with `noopener noreferrer`; the application does not fetch them.

The content and media endpoints verify the active publication for each request. Card PNG/PDF delivery uses immutable managed storage. A legacy-only card needs regeneration through the existing invitation flow before it can be approved. MP4 reuses the completed-job lookup, digest verification, stream cap and native range writer. Each approved asset route includes the publication revision, so an old URL cannot serve the new publication after replacement. A missing, replaced or revoked asset returns a neutral 404. Unpublishing prevents future fetches. A file already downloaded or an in-progress response cannot be recalled.

The public document, API and media use private no-store, no-referrer and noindex/nofollow. The public document uses a same-origin CSP. Invalid, unpublished and revoked slugs have the same generic unavailable page and API status. Owner and public microsite routes use separate bounded per-IP request budgets. WhatsApp sharing encodes the configured canonical link once. Its URL origin comes from `INVITEMAGIC_PUBLIC_ORIGIN`, which accepts HTTPS and loopback HTTP. When unset, public browsing works on the current host and canonical link sharing is unavailable.

Guest Management can copy a personalized website link after issuing an existing guest link. Its token is in a fragment and reaches only the eligibility request header and established RSVP flow. Public eligibility checks the live site's RSVP approval, token scope, active invitation, RSVP window and invited seat count. The response carries only the usable seat count. Eligible guests submit through the existing personalized RSVP endpoint. Direct website links do not grant RSVP permissions. The established standalone guest link continues to use its independent expiry and revocation rules.

The countdown requires an approved date, explicit wall-clock time and valid IANA zone. It converts to an instant without changing the source event. Daylight-saving gaps and overlaps are rejected. A date without a time displays as a date. The public page uses the published locale, displays an elapsed countdown state, and stops its timer on unmount. Story and closing fields are limited to 2,000 and 150 Unicode code points.

## API examples

For `/api/v1/invitations/42/microsite`, use the existing customer bearer token. `GET` returns `version: 0` before the first save. `PUT` accepts `{ "version": 0, "draft": { ... } }`. The draft contains the slug, theme, locale, explicit visibility flags and selected ceremony and media references. `POST /preview` returns a resolved preview and `fingerprint`. `POST /publish` accepts `{ "version": 1, "fingerprint": "<preview fingerprint>" }` and an `Idempotency-Key` UUID header. `POST /unpublish` accepts the current version. A successful save, publication or revocation advances the version.

Anonymous readers use `GET /api/v1/public/weddings/{slug}`. Its `revision` value can be used with `GET` or `HEAD /api/v1/public/weddings/{slug}/assets/{png|pdf|video}?revision={revision}`. The RSVP eligibility request uses `GET /api/v1/public/weddings/{slug}/guest` with `X-Wedding-Guest`. Personalized submission still uses the existing `/api/v1/public/guests/{token}/rsvp` endpoint.

## Retention, rollout and rollback

Back up the MySQL metadata and both storage roots at a consistent checkpoint. Include the two V008 tables, managed card files and cinematic video storage. The managed retention check now treats active microsite card pins as references. Approved videos retain their existing immutable completed-job asset rows. History rows remain for replay, and retired card files become eligible for the existing grace period when their last live reference is gone. The restored publication keeps its slug and pinned revisions even when the original storage root is offline.

Apply V008 through the existing Flyway deployment path. Set `INVITEMAGIC_PUBLIC_ORIGIN` to the intended public HTTPS frontend origin and preserve the existing storage, JWT, proxy and renderer configuration. Keep guest APIs and `/w/` same-origin with the built frontend. Before rolling back to a binary without microsite pin awareness, suspend old-binary retention and cleanup, account for any live pages, and retain V008 metadata and managed media. A restored or rolled-forward binary should use a compatible storage snapshot and the same canonical origin. The published routes return revocable data and should retain their no-store policy through the reverse proxy.

## Changed files

| Area | Files |
| --- | --- |
| Publication | `microsite/MicrositeController.java`, `MicrositeService.java`, `MicrositeStore.java`, `MicrositeModels.java`, `MicrositeOrigin.java`, `V008__wedding_microsites.sql` |
| Existing integrations | `cinematic/PublishedVideos.java`, `cinematic/VideoContent.java`, `storage/AssetCatalog.java`, `storage/AssetVersionRepository.java`, `auth/AuthRequestFilter.java`, `auth/SecurityConfiguration.java`, `controller/HomeController.java`, application properties and both message bundles |
| React and Spring bundle | `WebsiteEditor.tsx`, `WeddingWebsite.tsx`, `micrositeApi.ts`, `website.css`, existing invitation and guest pages, `PublicInvitation.tsx`, app routes, request client, messages, rebuilt `app.js` and `app.css` |
| Deployment and tests | `frontend/nginx.conf`, `scripts/ci/backend.sh`, `MicrositeIntegrationTests.java`, `FlywayMigrationTests.java`, `StorageRestoreTests.java`, `WeddingWebsite.test.tsx`, `wedding-microsite.spec.ts`, production Playwright configuration and token-safe test reporter |

## Verification commands

From the repository root in PowerShell with Java, Node and the existing FFmpeg tools on `PATH`.

```powershell
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe -CommandType Application).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe -CommandType Application).Source
```

Run the guarded database and container workflow from a Linux environment with Docker using `bash scripts/ci/backend.sh`. For Chromium, start a guarded V008 loopback fixture with the Task 6 reference catalog and video enabled. Set `E2E_MICROSITE=true` with the existing synthetic user variables, specify `E2E_BACKEND_URL` and configure `INVITEMAGIC_PUBLIC_ORIGIN` to that origin. From `frontend`, run `npm.cmd run test:e2e` and `npm.cmd exec -- playwright test --config playwright.production.config.ts`. The microsite scenario creates its own synthetic data and approved MP4.

This workspace retains the PowerShell verification harnesses in ignored `target/`. Run them in the order below with the FFmpeg test variables above set. They verify the disposable MySQL identity before seeding or migrating anything. Maven clean runs in a newly isolated copy under `target/`. `-KeepDemo` preserves the synthetic, loopback-only browser fixture only after all browser checks pass. [Backend harness](../target/microsite-full.ps1) · [Browser harness](../target/microsite/verify-browser.ps1)

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\microsite-full.ps1
.\mvnw.cmd -o -B -ntp -DskipTests package
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\microsite\verify-browser.ps1 -KeepDemo
ffprobe.exe -v error -count_frames -show_streams -show_format -of json target/microsite/microsite-video.mp4
ffmpeg.exe -v error -xerror -i target/microsite/microsite-video.mp4 -map 0:v -map '0:a?' -f null -
```

## Browser and media evidence

The synthetic Floral Romance website features Anaya Sharma and Kabir Dev at Gulmohar Courtyard in Jaipur. It is published in Hindi on the local Windows machine and returned 200 after restarting the final JAR against the retained disposable database. The loopback address is available while the local fixture is running. [Working synthetic website](http://127.0.0.1:18080/w/anaya-kabir-jaipur)

The 1366 px desktop capture uses English and the 360 px mobile capture uses Hindi. The owner entered the translated story separately, while ceremony titles and the approved card retain their original wording and language. [English desktop](samples/wedding-microsite/website-desktop.png) · [Hindi mobile](samples/wedding-microsite/website-mobile.png)

Chromium played the approved 1080 × 1920 H.264 High film through its native controls and downloaded the original PDF. The private video endpoint still required customer authentication. With a valid publication revision, the public video route returned 206 for a byte range, 200 for HEAD and 416 for a multipart range. FFprobe counted 555 frames at 30 fps for 18.500 seconds. Full FFmpeg decode succeeded. The live publication also returned its pinned PNG and a valid video byte range after restart. [MP4](../target/microsite/microsite-video.mp4) · [FFprobe](../target/microsite/microsite-video-ffprobe.json) · [PNG](../target/microsite/microsite-card.png) · [PDF](../target/microsite/microsite-card.pdf)

## Regression results

| Check | Result |
| --- | --- |
| Guarded Maven `verify` | 175 reported, 172 passed, 3 skipped, zero failures or errors. The skips were two Windows symlink cases and Task 6's separate collection benchmark. The required native FFmpeg regression ran. Elapsed Maven time was 9 min 9 s. [Log](../target/microsite-full.log) |
| Database and security | Fresh install and V007 upgrade passed. Five microsite integration tests passed. They cover owner isolation, strict payloads, unique slugs, concurrent publication, idempotency, stale approvals, old asset revisions, rate limits, RSVP scope and countdown offsets. |
| Restore | The isolated MySQL and asset-root restore passed with the original mount offline. It read the approved story and PNG and served a byte range from the restored pinned video transport fixture. The separate browser run used a playable native render. |
| Frontend | 49 Vitest tests passed. ESLint, TypeScript/Vite build and Spring asset publication passed. Vite leaves the two versioned runtime font URLs for Spring to resolve. [Vitest](../target/microsite-vitest.log) · [Build](../target/microsite-build-backend.log) |
| Earlier browser runs | The first parallel run exposed a shared video queue limit and an incorrect refresh assumption in the new test. The next run passed the microsite scenario, while two existing Studio scenarios selected concurrent drafts from the shared fixture account. The packaged browser suite now uses one worker and the microsite uses a separate synthetic owner. [First run](../target/microsite/playwright-spring-initial.log) · [Concurrent run](../target/microsite/playwright-spring-concurrent.log) |
| Packaged browser regression | All 4 Vite and 7 Spring-served Chromium scenarios passed. The microsite scenario verified reauthentication to the deep link, Back navigation, private preview, clipboard and WhatsApp links, anonymous playback, PDF download, hidden ceremony and guest data, guest RSVP, unchanged live draft, republish, and 404 responses for the page and assets after unpublish. It republished the synthetic site after verifying revocation. [Vite results](../target/microsite/playwright-vite.log) · [Spring results](../target/microsite/playwright-spring.log) |
| Final delivery bundle | The follow-up browser check verified the final package retained unsaved edits after six simulated minutes on another tab and warned on browser unload until the draft was saved. It also verified the restarted guest page at 320 px and the bundled Hindi font route. The served JavaScript hash matched the repository bundle. [Package log](../target/microsite-delivery-package.log) · [Browser check](../target/microsite/delivery-browser.log) |
| Docker and hosted CI | Bash syntax validation passed. Docker and hosted check results were unavailable locally. The container smoke now checks the unpublished document status, robots header and runtime font route through Nginx. |

## Limitations

The published site is link-viewable. Personalized RSVP is the only guest-token feature in this release. Existing standalone guest links can remain valid when the microsite is revoked. The microsite rate limiter uses the connection IP, so clients behind a shared proxy use a shared budget. Publication history and slug reservations are retained. Commercial review, hosted Linux workflow results and Docker smoke remain release gates.
