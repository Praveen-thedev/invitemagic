# InviteMagic — Task 6: Premium Wedding Template Collection

Version 1.0 | Proposed implementation specification for Codex

## 1. Objective and prerequisites

Build a commercially attractive, reusable collection of wedding template families for the existing static card and cinematic invitation engines. Prioritize design quality, multilingual readability, reproducibility, and compatibility over feature count. Work on `feat/premium-template-collection` after Task 5 and its prerequisites are merged and CI is green. Do not assume Task 5 is implemented: inspect Git history, working tree, actual repository, current catalog and entitlement model. Report any unmet prerequisite before integrating with the unified studio; do not overwrite local changes. The known baseline is Java/Spring Boot, MySQL 8.4, Flyway, React, Batik, PDFBox and FFmpeg; verify actual versions. Existing ROYAL_PALACE_01 is a cinematic template, not proof of a matching static family.

## 2. Scope and phased delivery

Phase 6A: inventory all existing templates, catalog API, seed migrations, cinematic registry manifests, fonts, artwork and licenses. Establish family metadata, design QA and reusable asset conventions. Phase 6B: deliver five complete families (existing Royal Palace plus Floral Romance, Divine Heritage, Black & Gold and Modern Elegance). Phase 6C: extend to ten families, adding Royal Rajasthan, Moonlight Romance, Destination Paradise, Sacred Beginnings and The Happy Couple. Treat these as sequential acceptance gates; do not claim later phases done without rendered evidence. Preserve original Royal Palace identifiers and bytes. Add a matching static variant only if missing. No new payment integration, photo upload, AI image generation service, admin editor, public website or new video engine. Couple caricature uses original generic illustrated figures, not personalized likenesses. Do not implement all phases in one unreviewable change; prepare 6A/6B first and report readiness for 6C.

## 3. Design briefs

| Family | Proposed code | Palette | Visual direction |
|---|---|---|---|
| Royal Palace | existing ROYAL_PALACE_01 | burgundy, antique gold | retain existing palace arches and original design |
| Floral Romance | FLORAL_ROMANCE_01 | blush #E8B7BA, ivory #FFF8ED, forest #365447 | botanical borders, generous whitespace, refined serif |
| Divine Heritage | DIVINE_HERITAGE_01 | deep green #234D3D, gold #B38A42, cream #FFF3D9 | original temple-inspired architectural silhouette, lamps, banana-leaf motifs |
| Black & Gold | BLACK_GOLD_01 | charcoal #19191D, gold #C6A15B, ivory #F4E9D4 | geometric Art Deco frames, restrained ornament |
| Modern Elegance | MODERN_ELEGANCE_01 | ivory #FAF7EF, sage #A1B19C, ink #263C32 | editorial typography, clean spacing, minimal botanical accents |
| Royal Rajasthan | ROYAL_RAJASTHAN_01 | terracotta, indigo, sand | jharokha-inspired arches, original patterns |
| Moonlight Romance | MOONLIGHT_ROMANCE_01 | midnight blue, champagne | starry sky, elegant silhouettes |
| Destination Paradise | DESTINATION_PARADISE_01 | teal, coral, cream | tropical foliage and coastal sunset |
| Sacred Beginnings | SACRED_BEGINNINGS_01 | vermilion, saffron, gold | respectful original traditional motifs, optional religious symbolism |
| The Happy Couple | HAPPY_COUPLE_01 | coral, mint, cream | festive generic couple illustration, playful accents |

Palette values are suggestions, not mandatory brand standards. Avoid making religious imagery a default for all weddings. Each family needs coherent typography, decorative vocabulary, ceremony colors and a recognizably distinct layout, not just recoloring the same SVG. Do not imply that a template suits only one regional or religious community.

## 4. Template contract and compatibility

Inspect current static template entity, DB-backed selection, SVG placeholders, localized text shaping, cinematic JSON schema and registry validation. Reuse existing contracts and package structure; the following conceptual names are not mandated classes. A family has stable public code, localized display name and description, category/tags, static variant reference(s), cinematic code/version reference(s), thumbnail references and capability indicators. Keep static and cinematic identities independent and map only valid pairs. No false claim that both formats are available if a variant is absent. Use an additive catalog adapter or bundled mapping if existing schema suffices; otherwise create the next available Flyway migration after checking current history. Never edit an applied migration or overwrite existing template versions. Maintain old invitation and render snapshot resolution. Pin all referenced manifests, artwork, fonts and digests for durable jobs; preserve previous bundled assets. Do not silently substitute newer artwork for a queued job. Fail closed on missing assets/version. Reuse existing licensing, entitlement and active-template rules. No invented prices or free/premium changes. No new endpoint unless existing API cannot represent catalog needs; document any additive contract and client compatibility.

## 5. Asset and design requirements

Static variants use existing renderer dimensions (verify actual 1080x1350 baseline), PDF layout and supported text fields. Cinematic designs use 1080x1920 viewBox and existing 576x1024 preview profile. Implement opening, couple reveal, ceremony-specific mappings, primary wedding fallback and closing, including all supported ceremony types and CUSTOM. Preserve existing resolver order, duplicates, empty selection and timing semantics. Use only motion presets and transitions supported by the current FFmpeg engine. No arbitrary scripting, external SVG references, user-provided markup, remote fonts, network fetches or relaxed XML allowlists. Use bundled Lora/Noto Sans Devanagari or other fonts only after license and renderer review. Original SVG geometry is preferred. If importing artwork, include author, origin, exact license, redistribution/commercial-use permissions, modifications and attribution; reject unclear licenses. Never copy the friend's wedding video or third-party designs. No stock placeholders or watermarks in production templates. Keep asset path validation and limits intact. Document font and artwork provenance in LICENSES.md and per-family manifest or inventory. Avoid embedding font binaries in reports.

## 6. Typography and quality rubric

Design at mobile viewing size first. Keep important text within safe areas, including during zoom/pan/crossfade. Use existing shaping, grapheme-safe initials, line wrap and bounded font scaling. Ensure long Hindi and mixed-script names, dates, addresses and hashtags are either legible or rejected through existing localized overflow handling, never clipped or silently omitted. No text over visually busy regions. Test contrast, spacing, alignment, consistent hierarchy, no overlapping text, and no decorative elements crossing text. Inspect actual rendered PNG/PDF and video frames, not source SVG alone. Score each family 1–5 on composition, typography/readability, visual distinction, consistency across scenes and motion safety; target >=4 in each dimension, with human review required for commercial approval. Automated checks cannot certify aesthetic quality. Use synthetic names and data only in documentation.

## 7. Frontend catalog

Integrate with existing unified creation studio and Cinematic Studio if merged; do not build parallel workflows. Show family cards with representative thumbnails, localized names, categories, available formats and existing entitlement status. Add simple category filter, search by localized name, empty/loading/error states, selection indication and responsive grid. Preserve keyboard access, visible focus, accessible image labels, mobile usability and browser routing. Avoid generating all cinematic thumbnails on initial catalog load: use bundled synthetic thumbnails where appropriate, lazy load, and reuse existing authenticated preview limits for personalized scenes. Do not expose private customer thumbnails or storage paths. Selection must retain correct variant/version on refresh and draft resume according to existing draft contract. Existing legacy templates remain discoverable and usable. Rebuild Spring-served frontend assets with the existing script.

## 8. Performance and security

Retain preview concurrency, pixel and output-size limits. Use the separate controlled Full HD rendering path for video. Do not increase queue, memory, thread or duration limits to mask design defects. Benchmark cold/warm catalog load and preview/render generation on the actual test machine; record scene count, resolution, elapsed time, file size and available resource observations. Compare against existing Royal Palace on identical fixtures and configuration; explain material regressions. Use bounded asset counts and manifest sizes consistent with current validation. Preserve owner isolation, no-store for private data, authenticated media ranges, durable storage and job fencing. Test invalid/missing template codes, unknown versions, disabled variants, tampered identifiers and unowned invitations. Use no live customer data for acceptance tests.

## 9. Implementation sequence

1. Inspect baseline, report existing catalog and Task 5 merge status; identify reusable APIs and assets.
2. Establish family mapping and catalog UI, add validation and license inventory; do not change rendering semantics.
3. Create Floral Romance end to end as a reference; render static PNG/PDF and every cinematic scene in English/Hindi. Encode and decode actual MP4 with existing FFmpeg. Review before duplicating pattern.
4. Complete Divine Heritage, Black & Gold, Modern Elegance and matching Royal Palace static variant if needed. Reuse only appropriate shared primitives; keep each family visually distinct.
5. Integrate selection, previews and draft resume; run migration tests if schema changes, regression tests and browser acceptance.
6. Generate contact sheets and sample videos; report 6A/6B status. Phase 6C is a separate review gate, not automatic completion.

## 10. Testing matrix and acceptance

- Registry/catalog tests: unique stable codes, versions, localized metadata, valid family pairings, asset existence, license inventory, malformed/unsafe SVG rejection, missing versions and deterministic digests.
- Static generation: each new family English/Hindi, normal/long/mixed-script inputs, valid PNG/PDF, legacy artifact compatibility.
- Cinematic: all supported scene kinds and fallback, custom/repeated ceremonies, persisted order, text overflow, grapheme initials, hashtag opt-in/out, preview dimensions, motion safe areas. Actual engine-generated contact sheet for every family and locale.
- Real MP4: at least one complete synthetic video per new cinematic family; cover both languages for every family with actual rendering where feasible, and explicitly report any unrun case. Verify full FFmpeg decode, FFprobe resolution, codec, duration and frame count, audio when selected, protected playback/download and unchanged source assets. No mocked video evidence. Verify accepted snapshots still resolve pinned template versions after restart or deployment.
- React tests: filtering, format availability, entitlement indicators, localized names, selection persistence, loading/error states, keyboard and mobile layout. Browser acceptance against real backend and Spring-served assets; verify draft resume and existing invitation routes if Task 5 is present.
- Full regression: prior messaging, ceremony scheduling, static generation, video rendering, sharing, storage restore, authorization and billing/entitlements. Use existing guarded disposable MySQL test harness; never execute destructive test DDL on developer or production DB. Run clean only in a safe isolated workspace, not on active target storage. Preserve diagnostic logs. Hosted Linux CI and Docker smoke must pass before merge; report unavailable checks honestly.

## 11. Local commands and operational notes

All following PowerShell commands: IntelliJ terminal, repository root `D:\Projects\invitemagic`, no administrator required. Verify branch and clean state before changes. After implementation use existing scripts and inspect package.json for exact supported commands. Example frontend checks:

```powershell
Set-Location 'D:\Projects\invitemagic'
git status --short --branch
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
```

Use existing guarded backend CI harness; do not blindly run database integration tests against configured local database. For manual video acceptance, stop current app and use `./scripts/dev/start-video.ps1` (PowerShell path `.\scripts\dev\start-video.ps1`) from repository root, provided launcher exists. Existing FFmpeg/FFprobe config and production defaults remain unchanged. Use local run instructions if script execution is restricted. No machine-specific executable paths in shared files. Keep generated videos/logs under ignored `target/` or a documented local artifact directory; copy before clean. Track only small synthetic contact sheets if repository policy permits. Rollback must preserve existing template references and additive schema; document any deployment restrictions.

## 12. Deliverables and definition of done

Create `docs/INVITEMAGIC_TASK_6_PREMIUM_TEMPLATE_COLLECTION_REPORT.md` with baseline commit, phase status, catalog inventory, architecture and schema decisions, exact changed files, template codes/versions/capabilities, asset provenance, visual QA results and limitations, desktop/mobile screenshots, synthetic rendered contact sheets, absolute local paths of sample MP4s, FFprobe and full-decode results, performance observations, test counts including skips/failures, commands with working directories, CI/Docker status and rollback instructions. Record actual outcomes, not planned assertions. Report whether Task 5 integration is verified. 6A/6B is complete only when five families (including existing Royal Palace) have usable supported static/cinematic variants, licensed assets, valid previews, real video evidence, working catalog and passing local regression; commercial visual approval and hosted CI remain explicit gates. Phase 6C expands the target to ten only after review. Do not commit, push, merge or deploy automatically.
