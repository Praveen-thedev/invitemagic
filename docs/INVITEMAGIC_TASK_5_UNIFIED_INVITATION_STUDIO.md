# InviteMagic — Task 5: Unified Invitation Studio

**Status:** Proposed implementation specification for Codex  
**Branch:** `feat/unified-invitation-studio`  
**Working directory (Windows):** `D:\Projects\invitemagic`  
**Deliverable:** A guided, resumable, multilingual invitation creation experience using existing production paths.

## 1. Objective and baseline

A nontechnical customer should be able to create a static card, cinematic video, or both without understanding rendering internals or navigating several unrelated panels. Keep the current Invitation Detail workspace, including its dedicated Cinematic Studio tab if merged, as the destination for managing completed invitations.

Known baseline from previous implementation reports: Java 25, Spring Boot 4.1.2, Spring Data JPA, MySQL 8.4, Flyway, React/TypeScript/Vite, Maven wrapper, npm, Apache Batik, existing PDF rendering, English/Hindi UI, English/Hindi/Hinglish messaging, owner-scoped wedding ceremonies, cinematic template registry, storyboard fingerprints, durable FFmpeg jobs and private MP4 playback. Video configuration uses `app.video.enabled`, `app.video.ffmpeg`, `app.video.ffprobe` and a local PowerShell launcher `scripts/dev/start-video.ps1`. These are reported facts, not a live repository audit. Verify actual versions, routes, schemas, billing rules and merged branches before coding. Do not assume V006 is the latest migration.

### Preflight (mandatory)

- Check current branch, clean status, history and latest merged PRs; do not discard existing work. Confirm Task 4 and the Cinematic Studio navigation refactor are merged or explicitly account for their absence. Report any dependency blocker rather than duplicating their functionality.
- Read existing creation/editing, template catalog, messaging, ceremonies, storyboard, video job, storage, authentication, entitlement, public sharing and React routing code. Trace a real creation request and its idempotency, publication and billing boundaries. Identify whether an existing draft facility can be extended.
- Record baseline test results and a short implementation plan. Use the existing guarded disposable MySQL test harness; never point destructive fixture commands at the developer database.

## 2. MVP scope and exclusions

In scope: authenticated creation wizard; format choice; compatible existing template selection; couple/primary wedding details; ordered ceremony schedule; caption/hashtag options; video options; private previews; durable draft save/resume; explicit generation; partial failure recovery; final downloads and existing sharing actions. Keep old creation and management routes functioning. Existing invitations need not be converted into drafts.

Out of scope: new template artwork collection, photo uploads unless already supported safely by the existing selected template, arbitrary text/graphic editor, new music uploads, public microsite, payment provider integration, new guest management features, new FFmpeg effects, changes to video limits, new infrastructure or a database engine migration. Family names and photos must not be promised or collected if no existing output contract can render them. Do not implement an unapproved free entitlement bypass for video or bundled output.

## 3. User journey and navigation

Use existing router conventions. Proposed private routes are `/invitations/new/studio` for entry and `/invitations/studio/:draftId/:step` for a resumable draft. Adapt to actual route layout and preserve legacy URLs. A draft URL is never a public share link. Existing invitations continue to use their existing detail and cinematic routes.

Entry from My Invitations: show a clear Create Invitation action that launches the wizard; keep the legacy flow accessible until parity is verified. Resume an unfinished draft from an owner-only list; show its last update, format and next action. Add a confirmed discard action for unsubmitted drafts. Never delete a generated invitation from a draft discard action.

Desktop: step navigation, primary form and a contextual preview column where space permits. Mobile: stacked layout with progress, one primary action and accessible controls; no horizontal overflow at 360px. Use existing design tokens and shared components; no additional UI framework. Preserve focus, keyboard access, field labels, error summaries, aria-current on active step and non-color-only status indicators.

### Step 1 — Design

Choose `CARD`, `VIDEO` or `BOTH`. These labels are UX concepts; map them to existing product/entitlement concepts rather than inventing billing semantics. Show actual available catalog entries only. CARD needs a static template; VIDEO needs a cinematic template; BOTH needs both. For VIDEO, if the existing domain requires a static invitation anchor, select a compatible existing static template explicitly (or use an existing documented default with clear disclosure); do not create a hidden chargeable card or expose its download without entitlement. If no safe anchor path exists, report the blocker and preserve the existing create-card-then-video flow until resolved.

Show supported locales, template thumbnail and output capability. Store exact template code/version where available. A disabled video renderer must not prevent card-only creation; communicate unavailable video generation and allow saving the draft. Never silently switch templates or formats.

### Step 2 — Couple and wedding

Reuse existing field constraints for bride/groom names, primary wedding date, venue, city and other fields actually supported. Use existing locale handling; preserve mixed scripts and Unicode normalization. Dates remain LocalDate values, no UTC conversion. Validate on server and client. Show what will appear on the chosen outputs. No invented family data.

### Step 3 — Events

Reuse the established ceremony DTOs, validation, type list and accessible reorder controls. Draft ceremonies have stable draft-local IDs; map them to real IDs at finalization. Maximum 30, ordered by display order, duplicates of a ceremony type allowed, custom titles supported. Same-day wall-clock start/end constraints remain unchanged. Allow zero additional ceremonies and preserve the primary wedding fallback. Card-only creation must not require additional ceremonies. Explain that current static cards may show only primary wedding information; never claim all events appear on a card unless the template supports that.

### Step 4 — Personalize

Select card/scene language independently from caption language. Existing UI locales en/hi; caption languages en/hi/hi-Latn. Reuse existing tones, hashtag generator, canonical validation and custom caption editing. Generate draft caption previews from validated draft data using shared pure generation logic; do not create a real invitation merely to call an owner-invitation endpoint. Optional hashtag and closing text; use existing cinematic limits. Choose music only from the existing licensed catalog, including silent mode. Display only supported options. Never accept filesystem paths, arbitrary URLs or FFmpeg filters as user input.

### Step 5 — Review and preview

Show a complete editable summary, format, template, schedule, caption, estimated video duration, music and any applicable existing price/entitlement information. Generate private previews from the draft without creating permanent assets, consuming paid generation credits or enqueuing video jobs. Reuse the existing renderer and preview security/resource limits, including PNG size, render permits and no-store behavior. If existing preview routes require a real invitation, introduce a narrowly scoped draft preview adapter around shared renderer services; do not fabricate owner IDs or bypass authorization. Use a detached immutable draft snapshot and revision fingerprint. Validate all selected scene text layouts before accepting generation (bounded preflight, no unbounded fan-out); provide actionable scene-specific overflow errors. Explain still previews are not animated MP4s. Changing any relevant field invalidates the accepted preview; stale revision returns 409. No final generation until the customer explicitly confirms the current revision.

### Step 6 — Generate and finish

Show a clear Generate action, not Publish (public publishing is separate). Confirm selected outputs and any existing charges before submission. Use existing reliable creation, asset publication and video job services. Return immediately for asynchronous video work. Show card and video statuses separately, with retry and resume actions. Keep card accessible if video fails and the customer has card entitlement. Link to the completed invitation detail and Cinematic Studio; show authorized download/playback and existing WhatsApp text share actions. Explain WhatsApp text links do not attach media automatically. Do not automatically create public links, send messages or charge again on retry. Existing explicit share/RSVP flows are unchanged.

## 4. Architecture and draft persistence

Prefer a small `studio` application module with thin HTTP controllers, draft orchestration service, repository, DTO validation, snapshot/preview adapter and finalization coordinator. Reuse existing domain services; do not duplicate rendering, queue, authentication, ceremony validation or billing business logic. Avoid cross-module access to private repositories where an application service contract already exists.

Proposed persistence if no existing suitable draft entity exists: `invitation_studio_drafts` with id, owner identity FK (use actual account/customer mapping), schema version, format, step, validated JSON payload, revision/version, status, linked invitation ID when created, created/updated timestamps and optional expiry metadata. Store bounded structured data, not images or videos. JSON must be typed, versioned, validated and allowlisted, with unknown fields rejected. No secrets, arbitrary file paths or raw user SVG. Add indexes for owner/updated time and status as needed. Use the next available Flyway migration only; never modify applied migrations. Verify actual MySQL JSON/constraints and migration conventions. Reuse an existing draft model if it meets these requirements instead of adding redundant tables.

Proposed statuses: `DRAFT`, `SUBMITTING`, `SUBMITTED`, `DISCARDED` (add recoverable failure state if required by existing workflows). Track output state separately from draft state: card and video each not requested/pending/ready/failed as applicable. Video job status is authoritative in the existing job table; do not maintain an independently mutable copy that can diverge. Keep linked IDs and operation results sufficient for recovery. Discard must not race finalization. Use owner-scoped list pagination (default 20, max 50). Proposed cap 10 active drafts per owner, enforce transactionally if introduced. No automatic deletion of draft data in this task without a reviewed retention policy; document privacy and future cleanup.

### Concurrency and saving

Use optimistic version checks for saves and discard. Autosave debounced (proposed 700ms), serialize in-flight mutations or use a correctly sequenced version-aware queue; never let an older response overwrite a newer edit. Show Saving/Saved/Save failed states. Next/Back must flush pending saves or explicitly handle failure. On 409, retain local unsaved data, offer reload and explicit reapply; never silently overwrite. Refresh restores persisted draft, not blobs. Do not store private wedding data or bearer tokens in new localStorage caches. Cancel obsolete preview requests and revoke object URLs on change/unmount. Route guards should not discard unsaved changes silently.

### Finalization, idempotency and failures

Define the exact commit/recovery boundary before implementation. Require expected draft version, accepted preview fingerprint (where applicable) and a stable idempotency key. Bind the key to owner, draft, immutable revision and request hash; same key/same input returns the existing operation, different input conflicts. Concurrent clicks/two tabs must not create duplicate invitations, duplicate ceremonies, duplicate video jobs or duplicate charges. Enforce at DB/service level, not only via disabled UI buttons.

Do not hold a DB transaction open during rendering, filesystem operations or FFmpeg work. Persist a durable finalization intent before external side effects; use existing reliable generation idempotency and publication contracts. Record/link results safely and make each step restart-recoverable; if existing durable orchestration is sufficient, reuse it. If not, introduce the minimum durable operation tracking needed, with state transitions and reconciliation documented. Never assume rollback of DB transaction rolls back files or payment. If a card is created but a later step fails, retry against that same invitation, not a new one. Persist actual ceremony ID mapping, approved caption and selected options before taking the video snapshot. Re-read current authoritative data under appropriate locks and obtain existing storyboard fingerprint for final video submission; do not substitute draft fingerprint for the existing API fingerprint. Retain the selected template digest/version and reject unsupported or changed template revisions clearly. After submission, treat accepted revision as immutable; edits to the completed invitation use existing editing workflows. Report exactly how copy-on-write affects the linked schedule.

## 5. Proposed API contract (adapt to repository)

All routes authenticated, customer role, owner-scoped, private/no-store. Use existing Problem Details and validation/i18n. Prefix proposed `/api/v1/studio/drafts`.

| Method | Path suffix | Behavior |
|---|---|---|
| POST | `/` | Create empty draft; 201 with ID/version |
| GET | `/` | Paginated owned drafts |
| GET | `/{id}` | Read draft and linked operation summary |
| PUT | `/{id}` | Save typed editable payload + expected version |
| DELETE | `/{id}` | Discard unsubmitted draft with expected version |
| POST | `/{id}/preview` | Validate current version; return private preview metadata/fingerprint |
| POST | `/{id}/preview/scenes/{sceneKey}` | Optional owner-scoped binary preview using current fingerprint |
| POST | `/{id}/finalize` | Accept current revision + idempotency key; 202 or existing operation result |
| GET | `/{id}/operation` | Resume/status; link authoritative output job/status |

Reuse existing routes where possible; no duplicate public endpoints. Define request/response DTOs, sample JSON, validation error field paths, and idempotency replay semantics in the implementation report. Use 401 unauthenticated, 404 for missing/unowned resources, 400 validation, 409 revision/idempotency/state conflict, 429 existing capacity limits, and existing sanitized service-unavailable semantics. Do not expose internal storage paths, raw encoder logs or owner identifiers. Apply bounded request body limits (proposed 64 KiB, reconcile with maximum valid payload; document and test actual chosen bound). Reject excessive nesting, arrays and invalid Unicode. If valid maximum schedule cannot fit, either choose a justified bound or split payload into bounded step saves; do not silently truncate.

## 6. Frontend implementation

Proposed components under `frontend/src/features/studio/`: `InvitationStudioPage`, `StudioStepper`, `DesignStep`, `CoupleStep`, `CeremoniesStep`, `PersonalizeStep`, `ReviewStep`, `GenerationStep`, `DraftResumeList`, and version-aware draft/save hooks. Adapt names to actual conventions. Reuse existing shared form, template catalog, ceremony, messaging and cinematic components by extracting pure presentational pieces if necessary. Do not mount existing invitation-only components with fake IDs. No duplicate video player or polling logic. Existing auth, fetch wrapper and locale switch remain authoritative. Poll only active operations with bounded backoff and stop when terminal/unmounted; resume by reading durable state on return. Background render must continue when navigating away. Use localized labels/errors for all steps in English/Hindi; Hinglish remains a caption language, not a new UI locale. Rebuild committed Spring-served frontend assets according to repository convention.

## 7. Security, privacy and compatibility

- Owner checks on every draft, preview, operation, linked invitation and binary access; verify anonymous, cross-owner and revoked authorization paths. Never trust submitted owner or invitation IDs.
- Reuse existing rate limits, resource permits, video queue caps, executable checks, media licensing and storage policies. No changes to `VideoTools` merely to enable wizard. No global enabling of FFmpeg. No user-controlled process arguments/paths.
- Validate template availability, entitlements and existing billing/credits on server. A preview or draft save must not charge or consume a render job. A new combined product may only be offered if existing policy permits it; document unsupported combinations instead of bypassing rules.
- Plain text rendering, existing SVG allowlist, no unsafe HTML, no external resource fetching, no private data in logs or URLs. No new analytics containing PII. Document backup/restore impact of new metadata and add coverage.
- Existing invitation routes, immutable PNG/PDF bytes, messages, schedules, links, RSVP, guest import and video history must remain intact. Keep production configuration unchanged unless a demonstrated requirement is approved.

## 8. Implementation sequence

1. Repository audit and route/domain map; identify actual existing draft and finalization mechanisms; record decisions.
2. Draft model/API and migration if necessary, validation, ownership and concurrency tests.
3. Wizard shell, routes, draft list/resume and localized form steps; responsive navigation.
4. Draft preview adapter and revision-aware preflight; test no permanent side effects.
5. Idempotent finalization coordinator with durable recovery, existing generation and video queue integration; test partial failures before wiring UI.
6. Generation progress, result links, existing download/share integration and full browser acceptance.
7. Rebuild backend-served frontend, run regressions, review screenshots, update runbooks, produce report. No automatic commit/push/deploy.

## 9. Test plan and acceptance criteria

Backend unit: validation, Unicode, allowed options, step completeness, deterministic fingerprint, mapping, state machine, same/different idempotency key, stale versions, maximum payload and ceremony cap. Integration on real disposable MySQL: fresh and upgrade migrations, owner isolation, concurrent saves/discard/finalize, restart at each durable finalization boundary, recovery after card creation and before video enqueue, no duplicate charges/jobs/assets, template revision changes, rollback/restore, old route behavior. Preserve original static asset hashes and existing share permissions. Test disabled video engine: CARD works, VIDEO/BOTH saved with honest unavailable state; no accidental job creation. Test existing billing restrictions if present.

Frontend unit: route guards, validation, autosave ordering and failures, 409 recovery, preview invalidation/blob release, resume, localization, inaccessible/invalid draft, disabled video, partial generation status, explicit confirmation, keyboard navigation. Real Chromium acceptance: CARD, VIDEO and BOTH where supported; create/resume after refresh, edit ceremonies, Hindi text and Hinglish caption, preview current revision, submit twice, leave and return during render, play/download actual generated MP4, static download, check owner isolation and no automatic publishing. Test mobile 360px and desktop. Use real encoder when available; do not report mocked video as actual media. Retain screenshots with synthetic data only. Verify previous features and existing CI test suite. Report skipped tests and reasons; hosted CI/Docker not run must be marked pending.

Definition of done: customer can create, save, leave and resume a valid draft, review actual supported previews, explicitly generate supported formats without duplicate side effects, recover from partial failure, and reach existing management pages. Existing direct creation still works. No unnecessary schema or infrastructure changes. No silent unsupported format, template or entitlement behavior.

## 10. Local commands and operational instructions

All commands below use regular IntelliJ PowerShell, no administrator privileges required. Stop existing backend before launching another instance. Do not run Maven clean in the active workspace if it contains valuable generated media; use a fresh test checkout and guarded disposable database as in prior reports.

```powershell
Set-Location 'D:\Projects\invitemagic'
git status --short --branch
# Only after prerequisite PRs are merged and working tree is clean:
git switch main
git pull --ff-only origin main
git switch -c feat/unified-invitation-studio
```

```powershell
Set-Location 'D:\Projects\invitemagic'
npm.cmd --prefix frontend ci --no-audit --no-fund
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
```

Verify actual npm scripts before executing. Backend full verification must follow the repository's guarded disposable MySQL harness, not an unqualified `verify` against local data. On Linux CI use the existing `scripts/ci/backend.sh` if still present; preserve diagnostics. For local manual video acceptance:

```powershell
Set-Location 'D:\Projects\invitemagic'
.\scripts\dev\start-video.ps1
```

If execution policy blocks the script, use the previously documented process-only `RemoteSigned` invocation; do not change system-wide security settings. Look for `event=video_tools_ready major=9` for the currently installed version (major may differ after upgrades). Open the configured application port, normally 8080. Use synthetic data for screenshots and media tests.

## 11. Required implementation report

Write `docs/INVITEMAGIC_TASK_5_UNIFIED_INVITATION_STUDIO_REPORT.md` with baseline commit/branch, verified stack, actual routes/screens, architectural decisions and deviations, schema/API examples, draft/finalization state diagrams, transaction and idempotency boundaries, compatibility/security review, changed files, reproducible commands with working directories, real test counts and evidence, desktop/mobile screenshots, generated media paths if applicable, actual blockers, and rollout/rollback instructions. Explain any existing billing constraints and format combinations not implemented. Do not claim hosted CI, Docker, production or external delivery verified unless actually run. Include a clear manual acceptance guide. Keep synthetic artifacts in appropriate ignored paths; commit only intentional source/docs/assets following project conventions. Do not commit secrets or local machine paths in shared configs. Do not commit, push, merge or deploy automatically.
