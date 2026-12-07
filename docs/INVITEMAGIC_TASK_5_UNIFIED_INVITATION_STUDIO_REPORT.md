# InviteMagic Task 5 · Unified Invitation Studio

## Baseline and scope

Work started at `6ccd8c1` on `feat/unified-invitation-studio`. The Task 4 rendering merge and Cinematic Studio navigation merge are ancestors of this branch. The supplied Task 5 specification was the only untracked file at preflight. The repository uses Java 25, Spring Boot 4.1.2, MySQL 8.4, Flyway, React, TypeScript and Vite. Baseline checks passed with 43 Vitest tests and 4 video engine tests.

The audit followed the router, customer session and owner checks, catalog, static preview and generation, invitation edits, ceremony schedules, message generation, storyboard snapshots, video admission and leases, storage publication, private downloads, shares and RSVP, Flyway history and deployment tooling. V006 was the latest applied-migration definition in the source. The existing generation operation table supports recovery of a card request but has no editable draft model. The generation and video paths contain no payment, credit or separate video-only entitlement contract.

**CARD** uses the existing PNG/PDF generation. **BOTH** explicitly includes a static card and uses the existing customer permission and video limits. **VIDEO-only** is unavailable. Existing video jobs require an invitation anchor, and the current creation and download contracts expose that anchor's card. This release does not introduce a separate entitlement or billing model.

## Routes and screens

| URL | Purpose |
| --- | --- |
| `/invitations/new/studio` | Start a draft, resume a draft, open a submitted draft's results or confirm discard. My Invitations links here. |
| `/invitations/studio/:draftId/design` | Format, compatible catalog designs and static design sample. |
| `/invitations/studio/:draftId/couple` | Couple, wedding date, venue and city. |
| `/invitations/studio/:draftId/events` | Ordered optional ceremonies, with stable draft-local UUIDs. |
| `/invitations/studio/:draftId/personalize` | Independent card, scene and message languages, existing tones, generated/custom caption, hashtag, closing text and licensed music. |
| `/invitations/studio/:draftId/review` | Saved revision summary, private card and selected scene stills, storyboard duration and explicit generation confirmation. |
| `/invitations/studio/:draftId/generation` | Card and video status, recovery, authorized playback/downloads, text sharing and management links. |
| `/invitations/new`, `/invitations/:id`, `/invitations/:id/cinematic` | Existing card form, Overview and Cinematic Studio. |

The wizard uses shared inputs, image/download controls, catalog data and the existing video panel. The navigation uses focusable links and `aria-current="step"`; the mobile layout stacks the preview below the form. English and Hindi interface strings follow the existing locale selection. Hinglish is available for captions. The review and the personalized preview use private requests. The WhatsApp action opens the saved text and tells the customer to attach media manually.

## Drafts and finalization

```mermaid
stateDiagram-v2
    [*] --> DRAFT
    DRAFT --> DRAFT: Versioned save or review
    DRAFT --> DISCARDED: Confirmed discard
    DRAFT --> SUBMITTING: Confirm revision, preview and key
    SUBMITTING --> SUBMITTING: Retry same generation intent
    SUBMITTING --> SUBMITTED: Card linked, video queued if requested
```

V007 adds `invitation_studio_drafts` with an owner foreign key, schema version, revision, step, typed JSON payload, preview fingerprint, submission key, linked invitation and job IDs, ordered ceremony ID mapping and timestamps. A customer can keep ten active drafts, enforced under a customer row lock. Lists are owner scoped and paginated. Discard marks a draft as discarded and the API stops returning it. The table retains draft content until a separate retention policy is approved.

The browser debounces saves by 700 ms and serializes them against the last successful revision. A save sends a snapshot of the current form. Its response updates the revision while newer local edits stay in the form. Step navigation and Save and exit flush outstanding edits. A stale save retains the local edits and offers a choice to reload or explicitly reapply them. An unsaved draft can also be recovered in the same signed-in browser session from the existing in-memory query cache. A hard refresh restores the durable payload after sign-in. Preview blobs are released on change or unmount.

```mermaid
sequenceDiagram
    participant Studio as Studio API
    participant Draft as Studio metadata
    participant Card as Existing card generation
    participant Queue as Existing video admission
    Studio->>Draft: Commit accepted revision, preview and key
    Studio->>Card: Create or resume under a stable derived UUID
    Card-->>Studio: Published card or existing processing state
    Studio->>Draft: Commit card link, ceremonies, ID mapping and caption
    opt Card and video
        Studio->>Queue: Read verified owned wedding and enqueue with its storyboard fingerprint
        Queue->>Draft: Commit job link and submitted state in the same transaction
    end
```

- Review checks the existing static design and renders through the shared preview permits into memory. Cinematic stills use the existing resolver and renderer. Preflight checks all selected scene text layouts against the existing bounded layout rules, with a scene key on overflow. The draft fingerprint binds the owner-scoped draft ID, revision, stored payload, card artwork digest, and selected cinematic template and music digests. Permanent media publication and video queue admission start after explicit confirmation.
- The version and fingerprint are checked under a row lock when accepting submission. The same key, revision and fingerprint return the accepted operation. A different key or revision conflicts. The stable derived card key reuses the existing generation lease, attempt cap and publication transaction, even if the caller disconnects after card publication.
- The card association, ceremony inserts and saved caption share one transaction. Copy-on-write edits to a published invitation retain the existing schedule-copy behavior. During a combined retry, Studio refuses to queue video if the linked wedding or schedule has diverged from the reviewed details. The final video enqueue uses the existing owned storyboard fingerprint and admission lock. The job linkage commits with that enqueue. The worker renders outside those transactions.
- A card failure or a failure between card publication and queue acceptance leaves the same intent available via Continue generation. An already linked card keeps its private downloads. The video table is authoritative for progress and terminal state. Automatic retry stays with the existing video worker; a terminal video can be rendered again through the management workflow as a new explicit render. No public link, external message or payment is created by finalization.

## API

All API operations require the existing customer role and bearer authentication. Draft reads, writes, previews and results use `Cache-Control: private, no-store`. Identifiers are server generated and request payloads cannot assign an owner or a linked invitation. Request bodies have a 96 KiB cap, strict known fields, bounded nesting and validated text. Ceremony drafts accept up to 30 rows; the cap allows the maximum supported schedule and message without truncation.

| Method and path under `/api/v1/studio/drafts` | Result |
| --- | --- |
| `POST /`, `GET /?page=0&size=20`, `GET /{id}` | Create, list summaries, read full draft. |
| `GET /capabilities` | Available formats and current video renderer readiness. |
| `PUT /{id}`, `DELETE /{id}?revision=1` | Versioned save or discard. |
| `POST /{id}/preview/caption`, `POST /{id}/preview` | Caption preview or complete private review with fingerprint and storyboard metadata. Both accept a revision. |
| `GET /{id}/preview/card`, `GET /{id}/preview/scenes/{sceneKey}` | Owner-scoped PNG for the requested current fingerprint. |
| `POST /{id}/finalize` | Accept explicit review with UUID `Idempotency-Key`; return 202 with durable draft state. |
| `GET /{id}/operation`, `POST /{id}/operation` | Read current operation or resume an already accepted submission. |

A card save can use this payload on a new draft.

```json
{
  "revision": 0,
  "step": "review",
  "payload": {
    "format": "CARD",
    "cardTemplate": "ROYAL_GOLD",
    "bride": "अनाया",
    "groom": "Kabir",
    "date": "2099-02-15",
    "venue": "Surya Palace",
    "city": "Jaipur",
    "cardLanguage": "hi",
    "sceneLanguage": "hi",
    "events": [],
    "captionLanguage": "hi-Latn",
    "tone": "SIMPLE",
    "includeHashtag": false
  }
}
```

Review sends the saved revision, for example `{"revision":1}`. Finalization sends that revision and the returned fingerprint under the `fingerprint` key, with an `Idempotency-Key` header. Invalid bodies return 400 and typed validation identifies the first field path, such as `payload.events[0].type`. Missing authorization returns 401, missing or unowned drafts return 404, stale revisions and conflicting submissions return 409, and capacity returns the existing 429 or 503 style responses. Final video rows and protected downloads continue to use the existing invitation APIs.

## Changed files

| Area | Files |
| --- | --- |
| Schema and application | `V007__invitation_studio_drafts.sql`, `studio/StudioDraft.java`, `StudioDraftStore.java`, `StudioController.java`, `StudioPreview.java`, `StudioFinalization.java`, `StudioPublication.java` |
| Reused services | `StudioCinema.java`, `VideoAdmission.java`, `SceneRenderer.java`, `CeremonyService.java`, `InvitationMessageService.java`, `TemplatePreviewService.java`, `SvgTemplateRenderer.java` |
| Security and locale | `SecurityConfiguration.java`, `AuthRequestFilter.java`, `CustomerMessages.java`, `HomeController.java`, `messages.properties`, `messages_hi.properties` |
| Frontend | `frontend/src/features/studio/`, `App.tsx`, `InvitationPages.tsx`, `CeremonySchedule.tsx`, `InvitationMessaging.tsx`, `VideoRenderPanel.tsx`, `messages.ts`, `app.css`, rebuilt Spring static JavaScript and CSS |
| Tests and operations | `StudioIntegrationTests.java`, `FlywayMigrationTests.java`, `useStudioDraft.test.tsx`, `unified-studio.spec.ts`, `playwright.production.config.ts`, Flyway adoption and deployment runbooks |

## Rollout and recovery

Validate current Flyway history, rehearse V007 against an isolated restored V006 backup, and apply the reviewed migration before serving the new wizard. Existing Flyway startup settings and V001–V006 are preserved. Continue to back up the database and private media volumes as one checkpoint, including Studio draft metadata, existing generation operations and queued video jobs. For app rollback, keep V007 and existing media in the database and revert the application bundle. Resume accepted Studio submissions from a compatible binary after recovery.

## Reproduce locally

Run from the repository root with a regular Windows PowerShell session. Frontend checks and asset publication used the existing npm scripts.

```powershell
Set-Location 'D:\Projects\invitemagic'
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
```

The local acceptance harness is [`target/video-configuration-fix/unified-verify.ps1`](../target/video-configuration-fix/unified-verify.ps1). It uses the existing `BootstrapTestDatabase` guard, an isolated MySQL 8.4 server on loopback port 13325, and separate private storage under `target/`. This harness and all generated media are local artifacts. The existing Maven classpath can be produced with the wrapper's dependency goal.

```powershell
.\mvnw.cmd -o -B -ntp -DskipTests test-compile dependency:build-classpath '-Dmdep.outputFile=target/video-configuration-fix-classpath.txt'
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\video-configuration-fix\unified-verify.ps1
```

The selected backend regressions are `AuthenticationAuthorizationTests`, `CinematicApiTests`, `VideoEngineTests`, `VideoDurabilityTests`, `StudioIntegrationTests`, `FlywayMigrationTests` and `StorageRestoreTests`. The harness passes the disposable DB identity, fixture URL and temporary storage settings to Maven and runs both Playwright configurations with synthetic credentials. It starts Spring Boot on port 18080, uses the Vite proxy at 5173 for the existing browser suite and sets `E2E_UNIFIED_STUDIO=true` for the packaged Studio acceptance tests.

For the fresh-workspace Maven verification, the local harness copies the source under `target/`, starts its own guarded MySQL fixture on port 13321, and runs `.\mvnw.cmd -o -B -ntp '-Dspring.datasource.password=' -DfailIfNoTests=true -Dvideo.requireEncoder=true verify` in the copy. It stops the fixture afterward.

```powershell
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe -CommandType Application | Select-Object -First 1).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe -CommandType Application | Select-Object -First 1).Source
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\unified-full-serial.ps1
```

For a manual check against a development-only database with V007 already applied, start the existing launcher, sign in, and open **Invitations → Create an invitation → Create a draft**. Choose **Card** or **Card and video**, complete the steps and try **Save and exit** before resuming. On Review, prepare a private preview, then confirm **Generate invitation**. Open the resulting card and video downloads and verify Overview and Cinematic Studio from the management links. An installation with video disabled still supports card generation and saving or previewing a combined draft.

## Verification and outputs

| Check | Result |
| --- | --- |
| Frontend lint, production build and Spring asset publication | Passed. The generated assets were copied by `build:backend`. |
| Vitest | 45 passed, 0 failed or skipped. The new tests cover saving in order, preserving edits made in flight and explicit reapplication after a conflict. |
| Guarded MySQL regressions | 45 passed, 0 failed or skipped. Covered V007 fresh/upgrade and metadata restore, ownership, invalid input and maximum request size, stale review, disabled video, simultaneous card finalization, card recovery, existing security and media storage. |
| Fresh-workspace Maven `verify` | 163 passed, 0 failures or errors, 2 skipped. Both skips were existing tests requiring unprivileged Windows symlinks. Real FFmpeg tests and Spring packaging passed. |
| Existing Vite browser suite | 4 passed, covering existing invitation, ceremony, messaging, sharing, RSVP, download and video management flows. |
| Spring-served browser checks | 2 existing packaged SPA tests passed. A separate targeted rerun passed 2 Studio cases using the rebuilt assets. |

The Studio browser scenarios covered saving and reopening a draft, generating a Hinglish caption from mixed-script names, preparing real private PNGs, confirmation, authorization, card exports and an actual combined video. The combined test replayed the original API request and verified the same invitation and video job IDs, one job in history, and an empty public share list. The browser refreshed, signed in again, resumed the job, and played and downloaded the MP4 at 360 px.

An initial full Maven run hit the existing public-preview coalescing timeout once. The serial rerun passed with the same preview limits and code. [Full verification log](../target/unified-full-serial.log)

The samples use the synthetic wedding of अनाया and Kabir at Surya Palace, Jaipur, on 15 February 2099. The combined sample includes a Haldi ceremony and the bundled Palace Dusk track.

| Browser download | Inspection |
| --- | --- |
| [PNG invitation](../target/unified-studio/studio-card.png) | 1080 × 1350, 144,236 bytes. Decoded as an image. |
| [PDF invitation](../target/unified-studio/studio-card.pdf) | 153,481 bytes. PDFBox opened and rasterized the single 595 × 842 pt page. |
| [Cinematic MP4](../target/unified-studio/studio-video.mp4) | 22.900 seconds, 4,969,315 bytes, H.264 High at 1080 × 1920, 30 fps, 687 decoded frames, AAC-LC audio. Both streams decoded fully with FFmpeg 9.1 and exit code 0. [FFprobe output](../target/unified-studio/studio-video-ffprobe.json) |

The targeted browser rerun used `target/video-configuration-fix/unified-browser-only.ps1`. The verification output is in `target/unified-studio-browser-run.log` and the per-test output is in `target/video-configuration-fix/unified-studio-browser-only.log`. Verify the MP4 independently from the repository root.

```powershell
$video = 'target/unified-studio/studio-video.mp4'
ffprobe.exe -v error -count_frames -show_streams -show_format -of json $video
ffmpeg.exe -v error -xerror -nostdin -threads 2 -i $video -map '0:v:0' -map '0:a:0' -f null -
```

## Screenshots

- [Desktop review, English interface, 1280 × 2090](samples/unified-studio/unified-studio-desktop.png)
- [Mobile generation and playback, Hindi interface, 360 × 2006](samples/unified-studio/unified-studio-mobile.png)

![English desktop review shows the wedding summary, Hinglish caption, card preview, and cinematic still](samples/unified-studio/unified-studio-desktop.png)

## Remaining limitations

Standalone video remains unavailable under the current invitation anchor contract. Studio retains discarded and submitted draft metadata until a retention policy is established. Card creation uses the existing synchronous card endpoint. If interruption leaves an accepted intent unfinished, Continue generation reuses the same operation. A terminal video rerender uses the existing Cinematic Studio workflow. The recovery test covers interruption after card publication before draft attachment; every process-kill boundary was not exercised. Hosted CI, Docker, production rollout and external WhatsApp delivery were outside this verification.
