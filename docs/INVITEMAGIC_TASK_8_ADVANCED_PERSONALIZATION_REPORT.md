# InviteMagic Task 8A and 8B · Advanced Personalization

## Baseline and scope

Work started on `feat/advanced-personalization` at `2bf63af`, the Task 7 merge. Task 5 merged at `9204776` and Task 6 merged at `4c39eac`. Their local reports document passing Studio, premium template, media and microsite verification. The hosted Task 7 check page was inaccessible in this session. [Task 5](INVITEMAGIC_TASK_5_UNIFIED_INVITATION_STUDIO_REPORT.md) · [Task 6](INVITEMAGIC_TASK_6_PREMIUM_TEMPLATE_COLLECTION_REPORT.md) · [Task 7](INVITEMAGIC_TASK_7_WEDDING_MICROSITE_REPORT.md)

Phase 8A implements the private photo workflow and its Floral Romance reference layout. Phase 8B adds curated styling, monograms and family lines. Both phases include the Studio persistence, rendering and microsite integration required to review the delivered features. Phase 8C awaits review.

## Supported designs

| Template pair | Portrait slot | Alternate palette | Text controls |
| --- | --- | --- | --- |
| Floral Romance, cinematic v1 | Square on the static card and film opening | Lavender garden | Lora serif or Latin italic, automatic or custom initials, and two optional family lines |
| Black & Gold, cinematic v1 | Illustrated layout | Midnight copper | Same lettering and text controls |

Hindi and mixed-script text use the existing bundled Devanagari fallback and grapheme-aware layout. Families without a capability entry use their existing designs. Combined output requires the matching cinematic code and version for the selected controls. Optional settings default to the original design. Base card SVGs, cinematic manifests, font files and previously applied Flyway migrations retain their existing bytes.

## Implementation

V009 adds `studio_couple_photos` and `invitation_personalizations`. Studio's existing draft JSON stores typed version 1 settings, a draft-scoped photo ID and three normalized integer crop coordinates. The existing expected revision and debounce drive autosave. Studio flushes changes before review and finalization. A switch to an incompatible design asks before clearing the settings. Uploaded photos remain private to that draft until explicitly removed, discarded or released during finalization.

The capability manifest defines palettes by approved tokens. The render adapter substitutes only the bundled palette values and shapes plain text into bounded outlines. The crop always resolves to a square inside the processed JPEG. Batik renders the trusted base and the adapter composites the crop onto the bounded output raster. PDFBox places the same final PNG in the PDF. Studio's cinematic preview and FFmpeg job use the same scene renderer and crop.

The Studio review fingerprint binds its draft revision, catalog digest, photo digest and existing template identity. Finalization uses the existing generation and video idempotency paths with a settings digest only for personalized requests. The accepted card gets an immutable design row. Personalized video snapshots use schema 2, pin the approved design and photo digest, and retain existing template and font checks. Previously queued schema 1 jobs keep their existing path. The worker rechecks photo integrity before rendering. Regenerating an accepted card with edited wedding details keeps the same personalization. Changing an accepted personalized card to a different template requires a new Studio draft.

## Photo security and lifecycle

The owner upload accepts an octet stream with an idempotency key and explicit permission confirmation. The UI accepts JPEG and PNG. Server checks use the actual signature, length, image dimensions and bounded local decoding. PNG chunks are CRC-checked, and animated PNG is rejected. JPEG EXIF and PNG eXIf orientation are applied before re-encoding as RGB JPEG. The source is discarded after processing. The normalized files omit the source EXIF, GPS, names and other metadata. Defaults are 10 MiB and 20 MP, with configuration constrained by those upper bounds. The derivative fits within 1280 px per side and 2 MiB. Two normalization operations can run concurrently. Upload rate and draft/account counts are bounded, with a ceiling of 6 photos per draft and 64 per customer.

Photos use opaque IDs under the existing managed private root in `couple-photos/`. The storage adapter checks canonical paths and rejects symbolic links. Photo view and delete check customer and draft scope, and all photo reads verify the stored length and SHA-256 digest. Preview paths are authenticated and no-store. A selected photo must first be removed from the saved draft. Deletion revokes access through a database tombstone and removes the normalized file after commit. A bounded sweep retries failed physical removals. Discarding a draft and completing an invitation release unused photos. The accepted derivative stays pinned for regeneration and video recovery. A process or storage failure with uncertain commit outcome can leave an unregistered derivative for operator reconciliation.

Task 7 continues to publish explicit, immutable card and film approvals. The public website payload does not include family fields, source photographs, storage paths or photo IDs. When the owner approves a finished artifact containing a portrait or family lines, guests can see that content in the approved artifact. Draft edits leave existing published files in place. Republishing chooses new approved media, and unpublishing revokes future site-mediated access. Previously downloaded copies remain with their recipients.

## Changed files

| Area | Files |
| --- | --- |
| Capability and data | `personalization/designs-v1.json`, `V009__studio_personalization.sql`, `Personalization.java`, `CouplePhotoCodec.java`, `CouplePhotos.java`, `InvitationPersonalizations.java` |
| Studio and security | `StudioDraft.java`, `StudioDraftStore.java`, `StudioController.java`, `StudioPreview.java`, `StudioFinalization.java`, `AuthRequestFilter.java`, localized backend message bundles |
| Storage and rendering | `InvitationAssetStore.java`, `LocalAssetStore.java`, `AssetStorageConfiguration.java`, `Artwork.java`, `CinematicText.java`, `SvgTemplateRenderer.java`, `PreviewPngRenderer.java`, `InvitationRenderer.java`, `TemplatePreviewService.java` |
| Card and film persistence | `GenerationRequest.java`, `GenerationTransactions.java`, `InvitationGenerationService.java`, `InvitationEditingService.java`, `MonogramGenerator.java`, `StudioCinema.java`, `SceneRenderer.java`, `VideoSnapshot.java`, `VideoPlans.java`, `VideoAdmission.java`, `VideoFrameEncoder.java` |
| Web | `DesignPersonalization.tsx`, `personalization.css`, Studio pages and API, binary API request support, English and Hindi messages, rebuilt Spring bundle |
| Verification | `PersonalizationTests.java`, `StudioPhotoIntegrationTests.java`, `FlywayMigrationTests.java`, `personalization.spec.ts`, Playwright production configuration |

## Rollout and recovery

Apply V009 with the existing Flyway deployment. Keep `couple-photos/` in the managed volume and back it up together with its metadata, Studio drafts and video snapshots. Published microsites continue to use the managed PNG/PDF and video roots already covered by Task 7. Drain or hold queued schema 2 jobs before changing to an older binary. Preserve V009 tables, photo files and generated artifacts across rollback. Restrict editing personalized cards through older binaries because those binaries cannot read the pinned styling.

## Rendered invitations

The browser generated all nine files under `target/personalization/` using fictional wedding details. Both Floral Romance card previews had the same SHA-256 as their final PNGs. The PDFBox check opened and rendered each single-page A4 PDF and compared its embedded image pixel-for-pixel with the 1080 × 1350 PNG. FFprobe identified every film as 1080 × 1920 H.264 at 30 fps with 555 frames over 18.5 seconds. FFmpeg decoded all frames of all three films without errors. The sample films use silent mode.

| Invitation | Actual exports | MP4 size |
| --- | --- | ---: |
| Floral Romance, English, Lavender garden | [PNG](../target/personalization/en-invitation.png) · [PDF](../target/personalization/en-invitation.pdf) · [MP4](../target/personalization/en-invitation.mp4) | 3,283,846 bytes |
| Floral Romance, Hindi and mixed script, Lavender garden | [PNG](../target/personalization/hi-invitation.png) · [PDF](../target/personalization/hi-invitation.pdf) · [MP4](../target/personalization/hi-invitation.mp4) | 2,960,012 bytes |
| Black & Gold, mixed script, Midnight copper | [PNG](../target/personalization/deco-invitation.png) · [PDF](../target/personalization/deco-invitation.pdf) · [MP4](../target/personalization/deco-invitation.mp4) | 3,090,548 bytes |

Visual review checked the card hierarchy, portrait position, matching accent colors, mixed-script glyphs and monogram, family lines, and controls at narrow and wide widths. Floral Romance preserves the same portrait framing across the crop widget, private stills, and generated card and film. Black & Gold retains its geometric artwork with the blue and copper palette. Primary text against the base background swatch measures 9.55:1 for Lavender garden and 13.83:1 for Midnight copper. [English opening preview](../target/personalization/en-opening-preview.png) · [Hindi decoded opening frame](../target/personalization/hi-decoded-opening.png) · [Black & Gold decoded opening frame](../target/personalization/deco-decoded-opening.png) · [PDF verification](../target/personalization/pdf-verification.log)

### Desktop Studio, English

![English desktop personalization controls and crop of a fictional couple](samples/advanced-personalization/personalization-desktop.png)

### Mobile Studio, Hindi

![Hindi mobile personalization controls and crop of a fictional couple](samples/advanced-personalization/personalization-mobile.png)

## Performance

Single local Chromium runs against the packaged service. Upload measures the click through the visible crop, review measures the private review round trip, and film measures the worker's recorded start-to-finish interval. The 2,444,348-byte synthetic PNG normalized to 67,286 bytes in both workflows. [English measurements](../target/personalization/en-measurements.json) · [Hindi measurements](../target/personalization/hi-measurements.json)

| Floral Romance fixture | Upload and crop | Review | Film worker |
| --- | ---: | ---: | ---: |
| English desktop | 276 ms | 670 ms | 23.58 s |
| Hindi mobile | 263 ms | 559 ms | 22.07 s |

## Verification

| Check | Result |
| --- | --- |
| Maven `verify` with MySQL 8.4 and FFmpeg/FFprobe 9.1 | 178 passed, 3 skipped, 0 failures. Security, private storage, Studio, prior migrations, V008→V009, and real encoder tests passed. Two Windows tests required unprivileged symlinks. The existing premium collection benchmark requires its optional output flag. [Backend results](../target/task8-verify.log) |
| Frontend lint, TypeScript, Vite and Spring asset build | Passed. [Lint](../target/personalization/lint.log) · [Build](../target/personalization/build.log) |
| Vitest | 49 passed across 9 files. [Frontend results](../target/personalization/vitest.log) |
| Chromium using Vite and a real backend | 4 passed, including private cinematic rendering across navigation and refresh. [Vite browser results](../target/personalization/playwright-vite.log) |
| Chromium using the packaged Spring Boot service | 10 passed, including desktop English, mobile Hindi and Black & Gold personalization. Existing catalog, authentication, invitation, Studio, cinematic and microsite journeys passed. [Packaged browser results](../target/personalization/playwright-spring.log) · [Restart and prior-binary compatibility checks](../target/personalization/browser-final.log) |
| Media | Nine personalized files generated. Required real FFmpeg integration tests passed. The final rerun reproduced all three PNGs and MP4s byte for byte, and the PDFs passed the embedded-image comparison. [PDF verification](../target/personalization/pdf-verification.log) · [FFprobe English](../target/personalization/en-ffprobe.json) · [FFprobe Hindi](../target/personalization/hi-ffprobe.json) · [FFprobe Black & Gold](../target/personalization/deco-ffprobe.json) |

Photo integration verified that unauthenticated or cross-owner reads fail, a photo ID from one draft cannot be selected by another, the source cannot be fetched as a static asset, same-key retries are idempotent, competing revisions conflict, and removal or discard cleans up unused private files. Browser verification kept the synthetic portrait pinned after generation and confirmed that editing website media settings left the published revision intact until republishing. The republished film accepted a public byte-range request, and unpublishing closed that media route.

The first backend run found invalid data in new test fixtures. The fixtures now include the existing Studio boolean and use the migration harness's accepted database name. The browser rerun also narrowed an ambiguous Hindi monogram selector to its input field.

## Remaining limitations

- Portraits use one fixed square slot in Floral Romance. Royal Palace, Divine Heritage and Modern Elegance retain their existing output. The standalone Cinematic Studio keeps its existing controls, and personalized films are generated through a matching combined package in Unified Studio.
- Hindi uses the same Devanagari font for both lettering choices. Lora Italic changes the Latin text in mixed-script invitations.
- The existing video entitlement and queue limits govern personalized films. The samples use silent mode. Customer audio, cinematic scene settings and unrestricted layout editing are outside this review.
- The Vite build reports the runtime-served microsite font URLs and a 513.55 kB minified JavaScript bundle (148.34 kB gzip). The rebuilt bundle loaded in the packaged browser tests.
- Docker is unavailable locally. Hosted checks, production deployment and owner review remain release gates. Phase 8C awaits owner review of the first two phases.

## Reproduce locally

From the repository root in PowerShell, use FFmpeg and FFprobe on `PATH`. Both local harnesses create and verify disposable MySQL instances and private asset roots before tests. The backend harness uses a fresh source copy under `target/` for Maven clean. The Chromium harness uses the packaged Spring Boot application and separate fixture ports. The full browser list runs serially to avoid shared legacy fixture drafts.

```powershell
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build:backend
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe -CommandType Application).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe -CommandType Application).Source
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\personalization\verify-backend.ps1
.\mvnw.cmd -o -B -ntp -DskipTests package
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\personalization\verify-browser.ps1
```

The fixture scripts and logs under `target/` are local evidence. From a fresh checkout with Docker, `bash scripts/ci/backend.sh` runs the repository's disposable MySQL and container checks. To rerun Task 8 browser acceptance alone against a new video-enabled, disposable Spring Boot fixture, install the premium catalog reference data, then run the following from the repository root. The fixture should serve the rebuilt SPA and be configured with its own private asset directory. [Premium fixture reference](INVITEMAGIC_TASK_6_PREMIUM_TEMPLATE_COLLECTION_REPORT.md)

```powershell
$env:E2E_BACKEND_URL = 'http://127.0.0.1:18088'
$env:E2E_PERSONALIZATION = 'true'
$env:E2E_PERSONALIZATION_PHOTO = (Resolve-Path target/personalization/synthetic-couple.png).Path
Push-Location frontend
npm.cmd exec -- playwright test --config playwright.production.config.ts --workers=1 personalization.spec.ts
Pop-Location
Get-ChildItem frontend/test-results-production -Recurse -File -Filter '*-invitation.*' |
  Copy-Item -Destination target/personalization
foreach ($name in 'en', 'hi', 'deco') {
  $video = "target/personalization/$name-invitation.mp4"
  ffprobe.exe -v error -show_entries 'stream=codec_name,width,height,avg_frame_rate,nb_frames:format=duration,size' -of json $video
  ffmpeg.exe -nostdin -v error -xerror -i $video -map 0:v -map '0:a?' -f null -
}
```

The photo fixture was generated with built-in ImageGen as an original fictional adult Indian couple in a garden, centered in a landscape 3:2 chest-up composition, with a dusty-rose sari, ivory kurta and warm afternoon light. It is synthetic test evidence and is excluded from the app bundle. Existing design artwork retains its MIT notice, with OFL 1.1 for Lora and Noto Sans Devanagari. [Ignored synthetic source](../target/personalization/synthetic-couple.png) · [Artwork and font inventory](../src/main/resources/cinematic/LICENSES.md)
