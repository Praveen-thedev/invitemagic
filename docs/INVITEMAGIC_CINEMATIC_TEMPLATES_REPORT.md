# InviteMagic Task 3 implementation report

## Baseline and behavior

Implemented on `feat/cinematic-templates` from `7036fc5`, the PR #12 merge. The repository already included multilingual invitation messaging and hashtags, the ceremony aggregate and private scheduler, and the CI correction that restored `ShapedCardText.outline`. Reviewed the Java 25 Spring Boot 4.1.2 app, MySQL 8.4 and Flyway history, owner resolution, immutable card storage, sharing, React localization, and the CI harness before integrating the feature.

Invitation Detail now has a private Cinematic Preview panel. Customers can choose a template version and scene language, select ceremonies, opt in to a saved or custom hashtag, supply a closing message, and generate a storyboard. The panel shows the estimated duration, transitions, thumbnails in persisted ceremony order, and the selected portrait PNG. Draft options and previews live in the current page, so a page refresh starts a new draft. Editing draft options or navigating away cancels obsolete browser requests and releases their blob URLs. A stale frame offers to reload using the current choices.

## Original Royal Palace artwork

![Synthetic ROYAL_PALACE_01 English and Hindi scene contact sheet](samples/royal-palace-contact-sheet.png)

The top row shows English and the bottom row shows Hindi. Each row depicts the opening monogram, couple reveal, selected ceremony, primary wedding fallback and closing. The examples use synthetic names, venues, dates and hashtags. The application produces individual **576 × 1024** PNGs from a **1080 × 1920** SVG viewBox. The contact sheet is documentation only.

`ROYAL_PALACE_01` version 1 includes seven original SVG layouts, using illustrated palace domes and windows, arched frames, floral ornaments and a dark palette with warm metallic detailing. The ceremony mapping selects warm, evening or default artwork. Each layout reserves space for its own text slots. The artwork and manifest are licensed under MIT in the bundled license inventory. [Artwork and template licenses](../src/main/resources/cinematic/LICENSES.md)

Latin text uses the redistribution of Lora from Google Fonts commit `b4c417dfee46b06751f094f0362b2d7a7e8c5eb3` (SHA-256 `822a6621ccbe8d97d20ac88c1c41f5615c9c2c202eaa75f272cd452aac6475a7`). Devanagari uses the existing bundled Noto Sans Devanagari face. Both include their SIL OFL 1.1 notices. The render uses these bundled files at runtime. [Pinned Lora upstream](https://github.com/google/fonts/tree/b4c417dfee46b06751f094f0362b2d7a7e8c5eb3/ofl/lora)

## Architecture

- **Registry.** Spring discovers the bundled versioned manifests at startup. Schema v1 defines localized names, portrait dimensions, scene kinds and keys, timings, text boxes, transitions, optional motion presets, asset references and ceremony mappings. Registry validation covers duplicate definitions, JSON fields and enum vocabulary, paths and media, asset existence, dimensions, text boxes, timing and all possible adjacent transitions. SVG assets are validated before they can enter the registry. The template digest covers manifest contents, both fonts and the artwork.
- **Snapshot.** A read-only MySQL `REPEATABLE READ` transaction resolves the owner, current wedding row, ordered ceremonies and the selected saved message. It returns a detached immutable snapshot with code, version, locale and fingerprint. The fingerprint uses HMAC-SHA-256 in a cinematic-specific domain and includes normalized options and relevant values, the invitation and root association, schedule revision and selected content, actual saved caption and hashtag values, and template digest. Only the opaque revision is returned. Caption text, addresses, map links, personal notes and database owner identifiers are absent from scene plans and manifests.
- **Resolution.** The plan is opening, couple reveal, one scene per selected ceremony, a primary wedding fallback if the selection contains no `WEDDING`, then closing. Omission selects all. An empty list selects none and keeps the primary fallback. Duplicate or unknown IDs return 400. Persisted display order controls playback. Repeated kinds have distinct keys derived from their ceremony IDs. Thirty ceremonies can resolve to 34 scenes. Timing uses integer milliseconds and subtracts each outgoing overlap. The final scene cuts with zero overlap.
- **Text.** Couple initials retain their first letter-containing extended grapheme. Font selection is deterministic per grapheme and preserves mixed Hindi and Latin text. Java measures and shapes text into vector paths with the existing card path encoder, and Batik rasterizes the resulting SVG. The existing card outline method and card font fallback are retained. The scene engine wraps on word or grapheme boundaries, reduces type within manifest bounds, and returns a localized error on overflow. Unsupported graphemes, including unsupported emoji, show `[?]` with a storyboard warning. Dates use localized month names and local date values. Times are Task 2 wall-clock strings. The closing uses supplied text or localized neutral copy and may show one opted-in hashtag.
- **Privacy.** The storyboard returns metadata and performs no PNG work. Each preview re-reads the owner snapshot and rejects obsolete fingerprints with 409 before rendering. Rendering runs after the transaction closes. Enrollment, generated card assets, messaging, ceremonies, generic links and guest links retain their existing paths. There is no persistence layer for the template or previews, and Flyway V001–V005 remain unchanged.

## API

All routes require a customer bearer token. Preview options and personal text go in the JSON request body. The UI locale for Problem Details comes from `Accept-Language`. Scene content uses `locale`, and the saved-message lookup optionally uses a separate `messageLanguage`.

| Method | Route | Result |
| --- | --- | --- |
| GET | `/api/v1/cinematic/templates` | Catalog of versions, localized display names, dimensions, supported locales and option capabilities |
| POST | `/api/v1/invitations/{id}/cinematic/storyboard` | Ordered scene metadata, canvas, warnings, timings and fingerprint |
| POST | `/api/v1/invitations/{id}/cinematic/scenes/{sceneKey}/preview` | A single private `image/png` for a current fingerprint |

Example storyboard body

```json
{
  "templateCode": "ROYAL_PALACE_01",
  "templateVersion": 1,
  "locale": "hi",
  "ceremonyIds": [12, 10],
  "includeHashtag": true,
  "messageLanguage": "hi-Latn",
  "closingText": "इस शाम की खुशियाँ हमारे साथ बाँटें"
}
```

For a preview, send the same object under `options` and the returned `snapshotFingerprint` at the top level. Send an optional `hashtagOverride` with `includeHashtag: true` to use the override instead of the selected saved hashtag. Authentication, owner and scene lookup, validation, stale state and capacity return 401, 404, 400, 409 and 429 respectively.

## Security and resource limits

- Catalog and invitation routes use the existing customer-role policy. Invitation and scene access are owner scoped. PNGs use `Cache-Control: private, no-store`, `nosniff` and `no-referrer`. Browser fetches use the bearer header and revocable blob URLs.
- The 64 KiB request limit also covers requests without a known length. Closing text is capped at 150 Unicode code points and hashtag validation follows Task 1. The engine accepts up to 30 ceremony IDs and checks the requested scene key and fingerprint format.
- The registry only accepts explicitly referenced relative bundled SVGs and checks filesystem assets against the resolved template directory. XML parsing disables DTDs, external entities, and XInclude, and applies a depth cap. The SVG allowlist excludes external references, scripts, event handlers, images, arbitrary CSS and foreign objects. Only local gradient references are supported. Customer text becomes Java-generated path geometry, and the Batik transcoder also disables scripts and external resources.
- Per process, at most two scene renders run at once. Acquisition is immediate and excess requests receive 429. The renderer has a 600,000-pixel allocation cap, 2 MiB PNG output cap and no disk writes, private image cache or executor queue. Batik errors return a sanitized Problem Detail. Browser preview loading is sequential within the active group of four scenes, and it releases the previous group's object URLs.

## Verification

| Check | Result |
| --- | --- |
| Focused backend and security | 10 passed on guarded native MySQL 8.4.11, including 9 new tests and the existing localized card-rendering regression. |
| Full Maven verify | Passed on disposable MySQL 8.4.11. Of 147 tests, 145 passed and two skipped. There were zero failures or errors. The packaged artifact and fresh, upgrade and restore paths passed. |
| npm lockfile install, lint, Vitest, TypeScript/Vite build and Spring bundle | Passed. 40 Vitest tests across five files. |
| Real browser and packaged Spring | Five Chromium tests passed. Three exercised Vite against the real backend and two exercised the packaged Spring bundle. Covered English and Hindi scenes, mobile layout, generation, stale recovery, public isolation, and existing sharing and ceremony flows. |
| Visual review | Inspected the synthetic contact sheet. Verified the portrait composition, clear couple and ceremony headers, localized Devanagari and Latin shaping, contrast, date/time hierarchy, and closing hashtag placement. |
| CI verification | Passed Bash syntax checks and the Java 25 test-harness compile and dependency classpath command in a fresh Git Bash working copy. The branch has no remote ref yet. Hosted Linux CI and Docker smoke were not run. |

Tests cover invalid manifest definitions, missing assets, disallowed SVG/XML, selection and ordering, repeated wedding types, fallback and maximum scene count, monograms, image dimensions, overflow and permit release. MySQL HTTP tests cover owner isolation, request limits, localized errors, stable and outdated fingerprints, card edits and schedule changes concurrent with reads, and preservation of PNG/PDF bytes, saved captions, ceremony schedules and existing public shares. Frontend tests cover bearer requests, visible-page loading, blob revocation and cancellation, stale draft recovery, localized errors and retries.

The existing `ReliableGenerationTests.symlinkedOutputCannotBePublished` and `LocalAssetStoreTests.symlinkEscapeIsRejected` tests skipped because this Windows environment disallows unprivileged symlinks. The synthetic contact sheet was regenerated by the passing engine test.

### Commands and evidence

Run from the repository root. The native test harnesses use a new loopback MySQL database and verify its exact disposable datadir before any fixture DDL. Maven `clean` ran in a working-tree copy under `target`, separate from local build and asset data.

```powershell
npm.cmd --prefix frontend ci --no-audit --no-fund
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
.\mvnw.cmd -o -B -ntp '-Dtest=CinematicEngineTests' '-Dcinematic.contactSheet=docs/samples/royal-palace-contact-sheet.png' test
```

Local fixture runs are in `target/cinematic-run-focused.ps1`, `target/cinematic-verify.ps1` and `target/cinematic-browser.ps1`, with logs in `target/cinematic-focused.log`, `target/cinematic-verify.log` and the browser run's `playwright*.log`. The browser harness runs `npm run test:e2e` and `npm exec -- playwright test --config playwright.production.config.ts` with a packaged Spring application, fresh test-account fixtures and local assets. The initial browser runs reached the public-route assertions after repeatedly opening the same links in both language passes. The final route matrix switches locales on each mounted public page and verifies both real metadata responses. Production rate limits were unchanged. Cancelled binary responses are handled as client disconnects. The repository's Linux workflow is `bash scripts/ci/backend.sh` with Docker and Java 25.

## Rollout, limitations and Task 4

Deploy the updated jar and the matching frontend bundle with the current V005 schema. The template registry starts from the packaged assets. Rolling back the application requires no schema change. Rendering is synchronous and limited to still PNGs. Animation, audio, FFmpeg, MP4 generation, uploaded artwork and public cinematic publishing are reserved for later work.

Task 4 can consume the immutable plan and pinned template digest with exact scene durations, offsets, transitions, motion presets, canvas coordinates and already resolved text. A future job should persist or otherwise retain the explicit revision it accepts so it can render the requested snapshot. This release keeps the revision and frames transient. It does not establish a durable render-job schema.

Design constraints include two fonts, one template, the 576 × 1024 preview size, and fixed text boxes per layout. Very long content can fail a scene preview even when the storyboard metadata is valid. The editor presents the server's localized overflow response and allows a revised draft or scene choice. Visual review used synthetic data and the browser run used Chromium.

## Changed files

| Area | Paths |
| --- | --- |
| Cinematic engine and API | `src/main/java/com/invitemagic/cinematic/` including `CinematicTemplate`, `CinematicTemplateRegistry`, `TrustedCinematicSvg`, `WeddingRenderSnapshot`, `WeddingSnapshotReader`, `MonogramGenerator`, `SceneResolver`, `SceneRenderer`, `StoryboardDtos`, `StoryboardService`, `CinematicController`, and `CinematicRequestLimit` |
| Existing integration | `auth/{SecurityConfiguration,ApiExceptionHandler}.java`, `event/ceremony/{CeremonyService,CeremonyType,CeremonyRequestLimit}.java`, `messaging/{InvitationMessageService,MessageText}.java`, `rendering/{ShapedCardText,CinematicText}.java` and `validation/BoundedRequestBody.java` under `src/main/java/com/invitemagic/` |
| Resources | `src/main/resources/cinematic/`, `fonts/{Lora-Variable.ttf,OFL-Lora.txt}`, `cinematic_text{,_hi}.properties`, `messages{,_hi}.properties`, `static/{app.css,app.js}` |
| React | `frontend/src/features/cinematic/`, `frontend/src/features/invitations/InvitationPages.tsx`, `frontend/src/api/client.ts`, `frontend/src/types/api.ts`, `frontend/src/i18n/messages.ts`, `frontend/src/styles/app.css` |
| Tests | `src/test/java/com/invitemagic/cinematic/{CinematicEngineTests,CinematicApiTests}.java`, the React tests in the cinematic feature folder, and `frontend/e2e/{real-backend,production}.spec.ts` |
| Documentation | `docs/INVITEMAGIC_CINEMATIC_TEMPLATES_REPORT.md` and `docs/samples/royal-palace-contact-sheet.png` |

The work remains unstaged. No commit, push or deployment was performed. The supplied Task 3 specification was present as an untracked file and was preserved.
