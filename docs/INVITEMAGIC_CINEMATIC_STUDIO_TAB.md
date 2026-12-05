# InviteMagic — Cinematic Studio navigation refactor

## Objective
Move the existing Cinematic Preview and video rendering workflow out of the long Invitation Detail page into a dedicated, route-backed in-app Cinematic Studio tab. This is a frontend navigation refactor, not a new rendering engine. Preserve all existing functionality.

## Baseline and branch
Inspect git status, current branch, router, InvitationPages.tsx, frontend/src/features/cinematic/, existing localization, API client and tests before editing. Do not discard existing Task 4 changes. Prefer a separate branch `feat/cinematic-studio-navigation` from main after Task 4 is merged and CI passes. If Task 4 remains unmerged, report the dependency and do not switch branches automatically. Java 25, Spring Boot, MySQL and Flyway are existing infrastructure; no database or backend changes are expected.

## Navigation and layout
- Keep the existing invitation detail URL as the default Overview. Use the actual existing router conventions, not a guessed route hierarchy. Proposed example: `/invitations/:id/cinematic` for Cinematic Studio.
- Add a prominent tab bar immediately below the invitation heading, before lengthy content. Reuse shared invitation header and owner context; avoid duplicate fetching where existing query infrastructure supports it.
- Required tabs: Overview and Cinematic Studio. Overview retains existing non-cinematic sections and actions. The user has only requested moving cinematic features; do not move ceremonies or messaging unless explicitly approved. Design the tab component so future Ceremonies and Messaging tabs can be added without redesign.
- Move the entire existing cinematic panel, including options, storyboard, scene thumbnails, warnings, music selection, render submission, progress, cancellation/retry if implemented, video history, playback and download. Do not leave a second mounted copy on Overview.
- Support direct links, refresh, Back/Forward, active state, keyboard navigation, accessible labels and responsive mobile layout. Use semantic route links and aria-current=page for navigation; do not use ARIA tab roles without full corresponding behavior. Keep English/Hindi translations in existing bundles.
- Keep the invitation ID in the route. Do not expose customer text, tokens, storage paths or rendering inputs in URLs. Preserve existing login and ownership checks, 401/404 behavior and private/no-store media requests. Direct navigation to an unowned invitation must not disclose metadata or video assets.

## State and lifecycle
- Render jobs are durable server-side; navigation must never cancel an accepted render job. Returning to the tab must reload job history and resume polling active jobs according to existing API behavior. Stop polling and cancel obsolete browser requests on unmount; do not create duplicate timers or duplicate jobs.
- Preserve existing transient storyboard semantics by default. Clearly communicate if unsaved storyboard choices are reset when leaving; preferably retain draft choices in invitation-scoped in-memory state during navigation if feasible without retaining private images or complicating the architecture. Never silently submit stale options. Reset state when changing invitation ID or signing out. Keep existing fingerprint/409 recovery.
- Revoke blob URLs and release media resources on unmount or invitation change; preserve range/authenticated playback behavior. Do not persist private content to localStorage or sessionStorage.
- Preserve keyboard focus, loading, error and retry states. No changes to FFmpeg readiness, job leases, storage, database, backend contracts or production feature defaults unless a confirmed defect makes a minimal change necessary and is documented.

## Implementation steps
1. Review current routes, shared invitation header and cinematic panel composition; document proposed route and files.
2. Extract/reuse a shared invitation shell and add route-based navigation. Preserve existing detail route and links.
3. Mount the existing cinematic panel only in Cinematic Studio; reuse existing components and API functions.
4. Verify lifecycle, draft behavior, polling, stale snapshots, localization and mobile accessibility.
5. Rebuild Spring-served frontend assets using the repository's existing build:backend command. Follow existing tracked asset conventions.
6. Run focused frontend tests and full frontend lint, test and production build. Run relevant backend regression and real-browser acceptance using the existing guarded disposable database harness. Never run destructive fixture DDL on the normal developer database.

## Acceptance tests
- Existing invitation detail URL still opens Overview with original PNG/PDF, ceremonies and messaging functions.
- Cinematic Studio is visible near the heading and navigates to its own route; cinematic controls are absent from Overview.
- Direct route load, refresh and Back/Forward preserve correct tab selection.
- English/Hindi labels, mobile layout and keyboard access work.
- Generate storyboard, select music, submit one real video job and play/download MP4.
- Leave the tab while a job runs; return and see the same job progress/completion, with no duplicate job submission.
- Verify request cancellation, polling cleanup, blob cleanup, cross-invitation isolation, unauthorized access and existing stale fingerprint handling.
- Verify existing static assets, messages, ceremonies and public/guest sharing behavior remain unchanged.
- Run relevant hosted CI after push; do not claim hosted CI or Docker pass unless actually executed.

## Windows commands
Terminal: IntelliJ PowerShell. Working directory: D:\Projects\invitemagic. Administrator: not required.
```powershell
Set-Location 'D:\Projects\invitemagic'
git status --short --branch
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
```
For real video manual acceptance, stop any existing backend and use the existing launcher from the same root:
```powershell
Set-Location 'D:\Projects\invitemagic'
.\scripts\dev\start-video.ps1
```
If local script execution is restricted, use the documented child-process RemoteSigned invocation; do not change machine-wide execution policy.

## Deliverables
Produce `docs/INVITEMAGIC_CINEMATIC_STUDIO_TAB_REPORT.md` with actual route names, changed files, screenshots (desktop/mobile, English/Hindi), draft lifecycle behavior, job polling behavior, tests and results, real MP4 acceptance evidence, limitations and CI status. No automatic commit, push or deployment. Keep the change focused; no new templates, video effects, billing or public publishing.
