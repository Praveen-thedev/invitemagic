# InviteMagic Task 7 — Smart Wedding Microsite

Status: proposed implementation specification. Branch: `feat/wedding-microsite`. This is the commercial roadmap Task 7, not the earlier observability task.

## 1. Objective and prerequisites
Build a mobile-first, personalized wedding microsite that combines approved couple details, ceremony schedule, invitation assets, hashtag, optional story, venue links and existing RSVP functionality into a shareable guest experience. Keep the existing private invitation and studio workflows intact.

Before coding, inspect the actual repository, current branch, CI, latest Flyway history, owner resolution, template registry, studio drafts, published asset versions, generic and guest share tokens, RSVP semantics, billing/entitlements, storage, video range delivery, localization and frontend routing. Verify Tasks 5 and 6A/6B are merged and green; report blockers rather than assume completion. Phase 6C may remain deferred with explicit approval. Use actual Java/Spring Boot/MySQL/React versions. No new infrastructure or dependencies unless justified. Do not implement payments, uploads, photo editing or an independent RSVP system.

## 2. User journeys
Owner: open existing invitation > Wedding Website tab > select appearance and locale > select which content to disclose > edit optional story and closing > preview privately > publish > copy link/share via WhatsApp > edit draft > republish or unpublish. Display clear draft/published state, last publication time, public URL, explicit privacy warning and current asset readiness. Unfinished changes must not silently alter the live site. Refresh and Back/Forward must preserve routes. Guests: open link without login, read approved details, watch permitted video, open venue directions, use eligible RSVP link. No technical terminology in customer UI.

## 3. Domain and persistence
Propose `wedding_microsites` (one per invitation; unique slug; draft payload/schema version; optimistic version; active publication reference; timestamps) and immutable `wedding_microsite_publications` (site ID, revision, validated public DTO snapshot, pinned asset IDs, template/theme version, timestamps). Adapt names to existing conventions. Use next unused Flyway migration; never modify applied migrations. Explicit foreign keys, indexes, bounded payloads, utf8mb4 and restrictive deletion consistent with current storage rules. Store normalized data, not arbitrary HTML. Enforce owner-scoped reads and writes and unique slug at DB level. Use stable lowercase ASCII slug with safe reserved-word policy and bounded length, e.g. 3–64 characters; suggest names plus random suffix on collision. Never disclose private data through collision errors. Do not recycle old published slugs to another account; preserve tombstones or equivalent reservation. Prefer stable slug after first publication; if rotation is needed, revoke old link atomically. No automatic public backfill of existing invitations.

Draft and public publication are distinct. Snapshot only fields selected by owner, resolved from a consistent read of invitation, current ceremony order, approved message and exact eligible asset revisions. Do not expose JPA entities or raw job snapshots. Publication is atomic: validate content/assets/entitlements, freeze public DTO, commit publication pointer with expected version. Concurrent edits/publish/unpublish return 409; duplicate publication retries with same idempotency key return original outcome; reject key reuse with different payload. Keep transaction short, no rendering or network calls while locks held. Existing public site stays available if republish fails. Define lock ordering compatible with invitation and ceremony services. Test card copy-on-write association changes and stale drafts; require renewed approval for changed inputs. Include a source revision/fingerprint in owner preview; reject stale publication. Private preview is owner authenticated and no-store.

## 4. Content and appearance
Use existing approved template families, with a small allowlisted theme mapping (Royal, Floral, Traditional, Modern if available). Use bundled licensed artwork and font assets; no remote trackers or customer-provided CSS/JS/SVG. Do not promise themes that are not implemented. Responsive hero, couple initials, names, date, optional story, hashtag, ordered ceremony cards, optional venue names/address/map links, video, static card/download, closing, RSVP and InviteMagic attribution as permitted by existing package rules. Every optional section has an explicit owner visibility toggle. Default to minimum disclosure; publication requires deliberate confirmation of names, date, schedule and venue details included. Never include phone, email, private guest list, internal IDs, storage keys, render job data or full private caption by default. Show only explicitly approved fields. Optional story max 2000 Unicode code points, closing max 150; normalize NFC and reuse existing validation. Text-only React rendering, correct Hindi/Latin shaping, accessible contrast and wrapping. Support English/Hindi labels and locale-independent proper names. No unsupported arbitrary HTML or external embeds.

Countdown requires explicit event local date/time and IANA timezone (suggest Asia/Kolkata for Indian weddings, editable/confirmed by owner). If only date is known, show date or day-based countdown clearly; do not invent ceremony time. Convert to instant with documented DST handling, validate zone, show completed state after target. Clean up client timers and respect reduced motion. Preserve Task 2 wall-clock data; do not mutate dates when publishing. Map links only approved HTTPS URLs, no credentials/control characters, no server fetch, open with noopener noreferrer. Display no map if absent.

## 5. Proposed API contract
Adapt endpoints to actual routing and conventions, avoid duplicate public share routes.

| Method | Path | Purpose |
|---|---|---|
| GET | /api/v1/invitations/{id}/microsite | Owner draft and publication state |
| PUT | /api/v1/invitations/{id}/microsite | Create/update draft with expected version |
| POST | /api/v1/invitations/{id}/microsite/preview | Owner-only resolved preview and revision |
| POST | /api/v1/invitations/{id}/microsite/publish | Explicit publish with version, preview revision and idempotency key |
| POST | /api/v1/invitations/{id}/microsite/unpublish | Revoke site with expected version |
| GET | /api/v1/public/weddings/{slug} | Approved published DTO only |
| GET/HEAD | /api/v1/public/weddings/{slug}/assets/{kind} | Approved pinned asset delivery, range support for MP4 |

Owner routes use bearer auth and existing customer ownership, 401 unauthenticated, 404 missing/unowned, 400 validation, 409 stale or conflict, 429 bounded rate limit; use localized Problem Details. Public routes return identical 404 for missing/unpublished/revoked/unauthorized gated content. Enforce entitlement at publication and delivery where current policy requires. Bound requests (e.g. 64 KiB), response sizes, public rate limits and asset streaming. No client-supplied storage paths, template filesystem paths or executable inputs. Public DTO contains only approved display content, opaque site/asset references as needed; never expose private download URLs or bearer tokens. GET side-effect free except existing bounded analytics if applicable; no arbitrary public write endpoints.

## 6. Privacy, delivery and RSVP
A slug is discoverable, not authentication. Clearly describe link visibility: anyone with link can view approved content in initial MVP. Optional guest-restricted site only if existing token model can enforce it end-to-end; do not simulate privacy with unguessable URL. Default noindex/nofollow via meta and X-Robots-Tag; noindex is not security. Public preview/metadata must not leak before publish. Use canonical configured public origin, not untrusted Host header; WhatsApp share URL encode once, no bearer tokens. Avoid third-party embeds/tracking. Do not log personal content, guest tokens or full share URLs. CSP, nosniff, Referrer-Policy and existing security headers; audit React routes and Spring SPA fallback. For link previews use generic safe metadata unless owner explicitly approves public details; no private preview image.

Reuse existing generic/guest RSVP contracts. If guest-specific tokens are required, only show RSVP action when valid guest context exists, or offer owner instructions to share existing guest-specific links; do not expose guest list, accept arbitrary guest IDs, bypass seat limits or allow public RSVP unless current backend explicitly supports it. Guest token scope must not expand asset permissions. Test expired/revoked/wrong-site tokens and guest isolation. Document exact behavior.

Serve only explicitly approved completed video and card asset versions. Reuse storage abstraction and existing validated Range handling (200/206/416, correct content type/length, HEAD semantics); no raw filesystem access. Verify active publication and asset entitlement on every request. Unpublish revokes future requests immediately; already downloaded files cannot be recalled. Use conservative no-store for private and public revocable resources; avoid service worker/CDN stale copies. Retention and cleanup must not delete assets referenced by active publications; integrate reference protection, backup/restore and deletion workflow, including rollback and orphan cleanup. Never silently substitute a new render for the approved one. Handle missing/corrupt asset gracefully, show unavailable state, log sanitized operational event. Publication does not trigger rendering or charges.

## 7. Frontend routes and UX
Owner: reuse invitation detail shell and add `Wedding Website` route-based tab (adapt route syntax to existing router). Public: `/w/:slug`, separate lightweight guest layout, no private navigation or auth redirect. Provide loading, retry, empty, unavailable, expired and unpublished states without leaking data. Owner editor sections: theme/locale, couple and story, ceremony selection, media and RSVP, visibility review, preview/publish. Explicit save or debounced versioned autosave using existing patterns; show saving/saved/conflict, never discard unsaved edits silently. Copy public URL only for active publication. Guest UI responsive 320px through desktop, keyboard navigation, semantic headings, accessible forms, lazy media, poster image, controls, playsinline, no autoplay audio, no forced video download. No fake countdown or stock artwork presented as production assets. Localize all new UI/error strings en/hi; preserve existing Hinglish message language semantics. Rebuild Spring-served frontend assets and verify deep links and refresh on packaged jar.

## 8. Implementation sequence
A. Audit and document existing contracts; decide migration and exact data model. B. Draft persistence/validation/versioning and publication snapshot service. C. Owner APIs and private preview; public read and asset security. D. Integrate existing RSVP and share behavior. E. Owner editor and public frontend with responsive design. F. Restore/retention/observability and rollout runbooks. G. Actual end-to-end acceptance and visual review. Stop and report if prerequisites or safe asset/RSVP contracts are unavailable; do not invent public write semantics or bypass entitlement.

## 9. Testing and acceptance
- Real MySQL fresh install and upgrade from latest schema; existing Flyway checksums unchanged; rollback prior binary read compatibility where applicable, document old binary write risks; backup/restore of public snapshot and pinned media with original root offline.
- Owner isolation, missing/unowned invitation, slug collisions, concurrent publication, stale preview/draft, idempotent retries, unpublish and republish, no implicit live edits, card edits and schedule version changes, empty schedules, missing video, asset deletion and retention.
- Public privacy: before publish and after revoke both 404; direct asset access denied; DTO allowlist; wrong-site asset, expired guest token, range and malformed range, no private data, URL injection, XSS, no SSRF, headers, rate limits, no auth bypass. Test actual guest RSVP eligibility and existing limits.
- Countdown timezone and past dates, date-only cases, localized content, long names/story, Hindi typography, reduced motion, keyboard navigation, mobile and desktop. Browser tests with synthetic account on actual backend and packaged frontend: publish, copy link, open separate anonymous context, play real MP4 if available, download approved card, RSVP eligible guest, edit draft without public change, republish, revoke, refresh deep links. Ensure existing static and cinematic generation, messaging, guest links and billing unchanged. Check previously generated asset hashes.
- Run full guarded Maven verify, frontend lint/Vitest/build and browser suites, hosted Linux CI and Docker smoke when available; report skips and environment limitations honestly. Never run destructive test DDL against normal local DB. Preserve diagnostics. Use actual generated media, not mocked success.

## 10. Developer commands (Windows)
Terminal: IntelliJ PowerShell; working directory D:\Projects\invitemagic; administrator not required. Verify clean state and prior PRs before switching.

```powershell
Set-Location 'D:\Projects\invitemagic'
git status --short --branch
git --no-pager log -5 --oneline
```

Use existing guarded test harness from repository root after inspecting actual scripts. For frontend checks (verify package scripts first):

```powershell
Set-Location 'D:\Projects\invitemagic'
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
```

For local video-enabled app, stop old instance first and use existing launcher if present:

```powershell
Set-Location 'D:\Projects\invitemagic'
.\scripts\dev\start-video.ps1
```

Do not change system execution policy or hardcode executable paths; follow existing launcher documentation. Do not commit, push or deploy automatically.

## 11. Deliverables and definition of done
Create `docs/INVITEMAGIC_TASK_7_WEDDING_MICROSITE_REPORT.md` with baseline commit, actual changed files, migration and API examples, privacy/RSVP decisions, storage retention and recovery, test counts and commands, CI status, limitations, synthetic public URL, mobile and desktop screenshots (no real personal data), sample media verification and rollout/rollback instructions. Acceptance requires owner preview and explicit publish, anonymous approved-only read, working approved video/card delivery, supported RSVP flow, revocation, version conflict handling, localized responsive pages, and regression tests. Hosted CI and visual review are merge gates; production deployment is separate. If a feature is deferred, mark it explicitly rather than declare full completion.
