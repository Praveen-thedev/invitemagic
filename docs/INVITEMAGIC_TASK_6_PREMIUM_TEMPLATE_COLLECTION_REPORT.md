# InviteMagic Task 6A and 6B · Premium Wedding Template Collection

## Baseline and phase boundary

Implementation started on `feat/premium-template-collection` at `9204776`, the Task 5 merge. The Task 5 source includes the private Unified Invitation Studio, V007 draft persistence, and the existing Cinematic Studio. Its local verification artifacts recorded 45 passing Vitest tests, 163 passing Maven tests with two Windows symlink skips, and real browser PNG/PDF/MP4 evidence. The hosted PR checks page was inaccessible in this session. Hosted CI, Docker and human commercial approval remain release gates.

The existing static allowlist named `ROYAL_GOLD`, `ROYAL_MAROON` and `FLORAL_PASTEL`. At preflight only the `ROYAL_GOLD` card SVG was bundled. The existing catalog continues to hide missing artwork through its availability check. The sole bundled cinematic template was `ROYAL_PALACE_01/v1`; that manifest and all of its artwork remain byte-for-byte unchanged. The collection expands to five families in this change. Phase 6C awaits review.

Phase 6A established the bundled family contract, license inventory, catalog presentation and render-review fixtures. Floral Romance was the Phase 6B reference. Its bilingual cards, scene previews and real MP4s were rendered and reviewed before the remaining families were produced. [Reference run](../target/premium-reference.log)

## Collection

| Family | Category | Card code | Cinematic code / version | Visual language |
| --- | --- | --- | --- | --- |
| Royal Palace | Palace | `ROYAL_PALACE_CARD` | `ROYAL_PALACE_01` / 1 | New midnight-and-antique-gold static companion with scalloped arches. Existing palace film. |
| Floral Romance | Botanical | `FLORAL_ROMANCE_CARD` | `FLORAL_ROMANCE_01` / 1 | Warm ivory, layered blush roses and forest-green type. |
| Divine Heritage | Heritage | `DIVINE_HERITAGE_CARD` | `DIVINE_HERITAGE_01` / 1 | Carved pavilion silhouette, green foliage and warm brass lamps. |
| Black & Gold | Art Deco | `BLACK_GOLD_CARD` | `BLACK_GOLD_01` / 1 | Charcoal ground, stepped gold geometry, and radiating fans. |
| Modern Elegance | Editorial | `MODERN_ELEGANCE_CARD` | `MODERN_ELEGANCE_01` / 1 | Thin editorial rules, asymmetrical ivory and sage panels, and a botanical line accent. |

Each collection card supports PNG and PDF. Each film supports English and Hindi scenes and the existing silent or licensed music modes. The Studio offers Card and Card + Video under its existing customer rules. The Cinematic Studio lists the new video variants alongside Royal Palace. The intake, storyboard and video job contracts still use distinct static and cinematic identifiers. New designs inherit the existing storage, verification, queue, resource, and permission rules.

## Architecture and rollout

The bundled inventory at `src/main/resources/templates/premium-families.json` defines each matching pair and its public metadata. `PremiumFamilies` validates it against the cinematic registry, card artwork and localized thumbnails at startup. The existing `GET /api/v1/templates` returns an optional family object on eligible active cards. Legacy consumers still have the existing identifiers, names and preview URLs. The public catalog and Task 5 Studio share localized search, category filtering and format indicators. Premium thumbnails load lazily from the existing preview URL with `size=thumbnail`, which serves a bounded, bundled render after the same active-design check. Personalized cinematic scenes still use the authenticated preview routes. The Studio's video availability label uses the existing renderer capability.

The current database schema supports the new catalog rows. Install the separately reviewed reference data in [premium-template-collection.sql](../src/main/resources/db/reference/premium-template-collection.sql) after preparing a compatible release and verifying the target database. The script inserts the five new codes and preserves saved identifiers, custom names and active flags when rerun. No Flyway migration changed or was added. A card can be hidden by deactivating its reference row. Bundled cinematic versions remain available under the existing cinematic registry rules, independently of static card activation.

The generator at `scripts/design/build-premium-artwork.mjs` emits the original vector assets and v1 manifests. Each new cinematic family bundles 13 local SVGs, five chapter roles and explicit mappings for all eight ceremony types. Ceremony symbols introduce a visual cue without covering the safe text area. Batik still produces 576 × 1024 scene previews and 1080 × 1920 video frames. New cards use the existing Batik and PDFBox path, plus the existing bundled-font outline layout for both languages. A bounded card layout returns a localized 400 before a new generation reservation if it cannot fit. Legacy card rendering follows its original text path.

Rollback keeps reference rows, public codes, pinned artwork and prior private media in place. Deactivate new card rows before rolling back to a binary that lacks their assets. Keep the compatible cinematic bundle available while accepted video work drains. Preserve its files for replay and private storage recovery. Never reuse a released code/version for changed artwork.

## Artwork and licensing

The new vector motifs are original InviteMagic artwork under the MIT license. The artwork contains no copied invitation illustrations or externally loaded assets. Lora and Noto Sans Devanagari use their bundled SIL Open Font License 1.1. The optional Palace Dusk soundtrack retains its CC0-1.0 license. [Artwork and font inventory](../src/main/resources/cinematic/LICENSES.md) · [music attribution](../src/main/resources/cinematic/music/LICENSES.md)

## Changed files

| Area | Files |
| --- | --- |
| Inventory, assets and reference data | `templates/premium-families.json`, five SVGs in `templates/wedding/`, ten localized PNGs in `templates/thumbnails/`, four v1 manifests and scene sets in `cinematic/`, `cinematic/LICENSES.md`, `db/reference/premium-template-collection.sql`, `scripts/design/build-premium-artwork.mjs`, `scripts/design/build-premium-thumbnails.mjs` |
| Backend | `PremiumFamilies.java`, `CinematicTemplateRegistry.java`, `TemplateService.java`, `TemplateResponse.java`, `TemplateController.java`, `TemplatePreviewService.java`, `SvgTemplateRenderer.java`, `InvitationRenderer.java`, `InvitationGenerationService.java`, the English and Hindi message bundles |
| Frontend | `FamilyCatalog.tsx`, `Templates.tsx`, `StudioSteps.tsx`, `InvitationStudioPage.tsx`, `types/api.ts`, localized messages and styles, regenerated Spring JavaScript and CSS |
| Verification | `PremiumCollectionTests.java`, `CinematicEngineTests.java`, `FlywayMigrationTests.java`, `FamilyCatalog.test.tsx`, `flows.test.tsx`, `premium-collection.spec.ts`, Playwright production config |

## Rendered evidence and visual QA

[Static PNG contact sheet](samples/premium-collection/collection-cards.jpg) · [PDFBox-rasterized pages](samples/premium-collection/collection-pdf.jpg) · [decoded English MP4 frames](samples/premium-collection/mp4-frames-en.jpg) · [decoded Hindi MP4 frames](samples/premium-collection/mp4-frames-hi.jpg)

Chromium captured the Spring-served catalog at 1280 px in English and at 360 px in Hindi. The mobile capture includes keyboard focus on the search field. [Desktop screenshot](samples/premium-collection/premium-desktop.png) · [Mobile screenshot](samples/premium-collection/premium-mobile.png)

The family sheets show every generated chapter role, the eight ceremony types, a repeated Haldi and the primary wedding fallback in both languages. A wedding ceremony suppresses the fallback in the main schedule. The suite renders the fallback separately so it can be inspected on the same sheet.

| Family | Storyboard previews | Composition | Type and readability | Distinction | Scene continuity | Text safety in motion |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| Royal Palace | [26 stills](samples/premium-collection/royal-palace-scenes.jpg) | 5 | 4 | 5 | 5 | 5 |
| Floral Romance | [26 stills](samples/premium-collection/floral-romance-scenes.jpg) | 4 | 4 | 5 | 4 | 5 |
| Divine Heritage | [26 stills](samples/premium-collection/divine-heritage-scenes.jpg) | 4 | 4 | 5 | 4 | 5 |
| Black & Gold | [26 stills](samples/premium-collection/black-gold-scenes.jpg) | 4 | 5 | 5 | 4 | 5 |
| Modern Elegance | [26 stills](samples/premium-collection/modern-elegance-scenes.jpg) | 4 | 4 | 5 | 4 | 5 |

These are implementation review scores out of five. The review checked generated static cards and decoded chapter frames in both languages. It prompted a margin adjustment in the static botanical artwork and its bundled thumbnails. Cinematic inputs had identical SHA-256 hashes before and after that adjustment. Black & Gold has the strongest text contrast. Modern Elegance uses deliberately quiet borders. Divine Heritage's pavilion sits close to the lower frame edge, below the text. Small ceremony metadata should be reviewed at phone playback size during commercial approval.

The synthetic static outputs are under `D:\Projects\invitemagic\target\premium-collection\<family>\<en|hi>\invitation-1.png` and `invitation-1.pdf`. Each PNG measured 1080 × 1350. PDFBox opened and rasterized each one-page PDF. The source fixture uses Anaya Sharma and Kabir Dev at Surya Palace on 15 February 2099. Mixed-script names and long supported venue text passed the bounded layout test, and excessive names returned 400.

## Video and performance

The ten verified MP4s are in `D:\Projects\invitemagic\target\premium-collection` with the filenames linked below. FFprobe reports H.264 High, 1080 × 1920, 30 fps. All English samples are silent. All Hindi samples contain AAC-LC audio. Full FFmpeg decode succeeded for every stream in all ten files. The test also reloaded each family's registered digest and resolved the pinned snapshot against the template registry.

The browser also created and downloaded a private Floral Romance MP4 through Task 5. It used the wedding fallback on an empty ceremony schedule and is 18.500 s with 555 frames, 1080 × 1920 H.264 High and 2,829,214 bytes. Full decode passed. Unauthenticated media returned 401 and an authenticated byte-range request returned 206. [Browser download](../target/premium-collection/floral-browser.mp4) · [FFprobe JSON](../target/premium-collection/floral-browser-ffprobe.json)

| Family and files | Duration / frames | File bytes EN / HI | Render and encode EN / HI | Attempt files after encode EN / HI |
| --- | --- | ---: | ---: | ---: |
| Royal Palace [EN](../target/premium-collection/royal-palace-en.mp4) · [HI](../target/premium-collection/royal-palace-hi.mp4) | 22.900 s / 687 | 4,958,008 / 5,082,413 | 32.912 s / 32.267 s | 11,439,685 / 12,782,553 |
| Floral Romance [EN](../target/premium-collection/floral-romance-en.mp4) · [HI](../target/premium-collection/floral-romance-hi.mp4) | 23.000 s / 690 | 3,440,311 / 3,585,657 | 28.443 s / 30.468 s | 8,073,401 / 9,456,319 |
| Divine Heritage [EN](../target/premium-collection/divine-heritage-en.mp4) · [HI](../target/premium-collection/divine-heritage-hi.mp4) | 23.000 s / 690 | 3,310,828 / 3,402,575 | 29.294 s / 31.867 s | 7,354,092 / 8,626,300 |
| Black & Gold [EN](../target/premium-collection/black-gold-en.mp4) · [HI](../target/premium-collection/black-gold-hi.mp4) | 23.000 s / 690 | 3,130,455 / 3,212,651 | 33.393 s / 54.834 s | 6,936,107 / 8,190,829 |
| Modern Elegance [EN](../target/premium-collection/modern-elegance-en.mp4) · [HI](../target/premium-collection/modern-elegance-hi.mp4) | 23.000 s / 690 | 2,141,277 / 2,256,683 | 46.580 s / 41.079 s | 4,878,645 / 6,201,184 |

Measurements used the same synthetic couple, venue and Haldi in five scenes with FFmpeg 9.1 on Windows, two encoder threads and the existing render profile. Attempt-file bytes are the sum after encoding, including MP4 and intermediates, before cleanup. This run overlapped browser and backend tests toward the end, so elapsed differences for Black & Gold Hindi and Modern Elegance cannot isolate artwork cost. Output sizes and attempt-file bytes were lower than Royal Palace across all new films. Static card publication to sample files took 0.824–1.906 seconds per locale. Thirteen preview PNGs took 3.271–10.490 seconds per family and locale, including the retained Royal Palace baseline. No engine limits changed.

The initial catalog request on the final fixture measured 25.6 ms and its immediate repeat took 11.0 ms for 3,082 bytes of JSON. Full-size synthetic preview first/repeat times in milliseconds were Royal Palace 459.1/14.4, Floral Romance 440.7/24.1, Divine Heritage 346.7/13.5, Black & Gold 287.0/15.4, Modern Elegance 347.7/20.9 and legacy Royal Gold 502.3/23.5. English and Hindi Floral bundled thumbnails weighed 51,383 and 47,202 bytes. Consecutive loopback fetches took 5.2/4.7 ms and 4.9/24.9 ms respectively, while the browser regression ran. The ten thumbnail files total 413,173 bytes. Regenerating the final static cards took 0.376–1.263 s each, while sets of 13 chapter previews took 1.688–6.119 s. [Final static render log](../target/premium-static-final.log)

## Local verification

The test environment used Temurin OpenJDK 25.0.4.1, Spring Boot 4.1.2, MySQL 8.4.11, Flyway 12.4.0, Batik 1.18, PDFBox 3.0.8, FFmpeg and FFprobe 9.1, Node 24.19.0 and Playwright Chromium. The database and asset roots were disposable loopback fixtures detached from configured customer storage.

| Check | Result and evidence |
| --- | --- |
| Initial Windows backend and integration | Maven `verify` reported 169 tests, 0 failures, 0 errors and 3 skips. Two require Windows symlink privileges. The third is the opt-in collection media benchmark, run independently below. The initial full run started before bundled thumbnail delivery. [Log](../target/premium-full-initial.log) |
| Final backend run with concurrent browser verification | The existing Royal Gold `sixConcurrentServiceRequestsCoalesceWithoutDatabaseTransaction` test hit the 1,000 ms wait in `PreviewCache` and returned 503. The same timing-sensitive failure appears in the Task 5 baseline logs. All other executed tests passed. The regression suite was rerun in isolation with its original limits. [Failure log](../target/premium-full-preview-capacity.log) |
| Final isolated Windows backend and integration | Clean Maven `verify` passed with 169 tests reported, 166 passed, 3 skips, zero failures and zero errors in 6 min 11 s. The isolated run passed the Royal Gold concurrency test with the existing timeout. The Spring Boot JAR packaged successfully. [Log](../target/premium-full.log) |
| Actual sample generation | Three collection tests passed with zero skips. Rendered 10 PNG/PDF pairs, 130 cinematic stills and 10 decoded MP4s. Verified bilingual overflow, mixed script, ceremony repetition, fallback, PDF rasterization and pinned registry digest resolution. [Log](../target/premium-collection.log) |
| React and Spring assets | 47 Vitest tests passed. ESLint, the TypeScript/Vite production build and `build:backend` passed. |
| First browser run | The Hindi catalog exposed capacity contention when several tiles requested full PNGs. The collection switched to bundled thumbnails and reran the full browser suites after the fix. |
| Final Chromium run | 4 Vite regression scenarios and 6 Spring-served acceptance scenarios passed, including English and Hindi catalog, legacy cards, Task 5 draft resume, private previews, combined generation, playback, owner-only ranges and MP4 download. The guarded compatibility fixture also re-read retained cards, messages and shares through the previous-release smoke check. [Vite results](../target/video-configuration-fix/premium-playwright.log) · [Spring results](../target/video-configuration-fix/premium-playwright-production.log) |
| Hosted CI and Docker | Hosted Task 5 PR checks were inaccessible. Docker was unavailable in this Windows session. The existing Linux workflow remains the container smoke gate. |

## Reproduce locally

Run the following in PowerShell from the repository root. Use the committed CI harness below for the full database regression. The focused media test uses temporary storage and does not require a database.

```powershell
Set-Location 'D:\Projects\invitemagic'
git status --short --branch
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe -CommandType Application).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe -CommandType Application).Source
.\mvnw.cmd -o -B -ntp '-Dtest=PremiumCollectionTests' '-Dpremium.samples=target/premium-collection' test
ffprobe.exe -v error -count_frames -show_streams -show_format -of json target/premium-collection/floral-romance-hi.mp4
ffmpeg.exe -v error -xerror -i target/premium-collection/floral-romance-hi.mp4 -map 0:v -map '0:a?' -f null -
```

Run `node scripts/design/build-premium-artwork.mjs` to regenerate the SVG and manifest source. After generating the sample PNGs, run `node scripts/design/build-premium-thumbnails.mjs target/premium-collection` with FFmpeg on `PATH`. On a Linux environment with Docker and Java 25, run `bash scripts/ci/backend.sh` from the repository root for guarded MySQL regression and the existing container smoke. Use a fresh isolated worktree if cleaning Maven output.

This workspace retains the local verification harnesses in ignored `target/`. From the repository root, run them sequentially with the FFmpeg variables above set. These harnesses start their own MySQL instance, check its data-directory identity and write local logs. The backend harness cleans only its fresh source copy. [Local backend harness](../target/premium-full.ps1) · [Local Chromium harness](../target/video-configuration-fix/premium-browser.ps1)

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\premium-full.ps1
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\video-configuration-fix\premium-browser.ps1
```

For Spring-served browser acceptance, start a disposable local MySQL instance and use `BootstrapTestDatabase` to create a fresh fixture schema. Load the reviewed reference data into that fixture and start Spring with `scripts/dev/start-video.ps1`. Set `CEREMONY_TEST_ORIGIN` and `E2E_BACKEND_URL` to the fixture backend URL. Set `CEREMONY_TEST_LOGIN` and `CEREMONY_TEST_PASSWORD` to synthetic credentials, then run `node frontend/e2e/ceremony-restart.cjs save target/browser-state.json` from the repository root. For the shared-schedule regression, use two invitations owned by the seeded user for the same event and set their IDs in `E2E_SHARED_FIRST` and `E2E_SHARED_SECOND`. Enable all acceptance scenarios by setting `E2E_VIDEO`, `E2E_UNIFIED_STUDIO` and `E2E_PREMIUM` to `true`. Run both suites from `frontend`.

```powershell
Set-Location frontend
npm.cmd run test:e2e
npm.cmd exec -- playwright test --config playwright.production.config.ts
```

## Remaining limitations

The catalog rows require the explicit reference-data install for each environment. Static and video variants continue under their existing entitlement and capability rules. Screen captures use Chromium. Human commercial design approval, hosted Linux CI and Docker smoke remain pending. Phase 6C awaits review of this collection.
