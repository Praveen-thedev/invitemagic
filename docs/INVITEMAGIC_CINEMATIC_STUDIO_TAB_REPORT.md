# InviteMagic Cinematic Studio

## Routes and interaction

| URL | Content |
| --- | --- |
| `/invitations/:id` | Overview with the existing invitation image, PNG and PDF downloads, PDF preview, design link, guests, RSVPs, ceremonies, sharing and messaging. Existing invitation links still open here. |
| `/invitations/:id/cinematic` | Cinematic Studio with storyboard options, preview images, warnings, music, rendering, progress, cancellation, history, playback and MP4 download. |

The two links sit immediately below the shared invitation heading. The active link uses `aria-current="page"`. Both links work with Tab and Enter and use the browser's history. English and Hindi labels use the existing dictionaries. At narrow widths the links share the row, and the Studio's settings and storyboard stack vertically.

The shared shell loads the invitation through the existing authenticated detail API. An unowned or unavailable invitation stops at the existing error state before either tab's content loads. Spring Boot serves the SPA document at the new URL, including on a refresh. The protected APIs continue to enforce authorization independently. Because the current sign-in session is held in memory, refreshing a private page requires signing in again and returns the user to that same page.

## Draft and job lifecycle

The Studio mounts a single cinematic panel. Leaving it or changing invitations unloads the panel and discards the transient storyboard, unsaved choices and selected music. The Studio explains this behavior inline. Returning starts a fresh draft and supports the existing stale-fingerprint recovery while the Studio remains open. Browser navigation stops polling and aborts pending browser reads. Private preview and playback media stay in memory, and cleanup revokes their blob URLs.

Accepted video jobs continue on the existing server worker. Returning to the Studio reloads the invitation's video history immediately and resumes polling active jobs. A completed job can be played or downloaded without generating another storyboard.

## Changed files

| Files | Change |
| --- | --- |
| `frontend/src/app/App.tsx`, `frontend/src/features/invitations/InvitationPages.tsx`, `frontend/src/components/UI.tsx` | Nested route and shared invitation shell, with separate Overview and Studio content. |
| `frontend/src/i18n/messages.ts`, `frontend/src/styles/app.css` | English and Hindi labels, draft explanation and responsive route links. |
| `frontend/src/features/cinematic/CinematicPreview.tsx`, `frontend/src/features/cinematic/VideoRenderPanel.tsx`, `frontend/src/api/client.ts` | Abortable reads and fresh video history on re-entry. |
| `src/main/java/com/invitemagic/controller/HomeController.java`, `src/main/java/com/invitemagic/auth/SecurityConfiguration.java` | Serve the SPA document at the new route. |
| `frontend/src/features/cinematic/VideoRenderPanel.test.tsx`, `frontend/e2e/real-backend.spec.ts`, `frontend/e2e/production.spec.ts` | Browser navigation, authentication, rendering, media and cleanup coverage. |
| `src/main/resources/static/app.css`, `src/main/resources/static/app.js` | Rebuilt Spring-served frontend bundle. |

The work used the existing `feat/cinematic-studio-navigation` branch at `395ffb5`, which includes the Task 4 merge. FFmpeg setup, video job storage, database schema, migrations and API contracts were preserved.

## Verification

From the repository root in Windows PowerShell, the following frontend checks passed.

```powershell
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
```

Vitest ran 43 tests across six files, including aborting an in-flight video history read on unmount and the existing storyboard, fingerprint, and blob cleanup coverage. The targeted Maven regression ran 32 tests with zero failures, errors or skips across `AuthenticationAuthorizationTests`, `CinematicApiTests`, `VideoEngineTests` and `VideoDurabilityTests`.

The disposable MySQL 8.4 fixture used the existing guarded bootstrap, isolated assets and synthetic accounts. Browser checks target Vite on loopback port 5173 and the rebuilt Spring-served bundle on loopback port 18080. Local browser testing used Playwright Chromium. Hosted CI, Docker and production deployment were outside this run.

| Browser command | Verified behavior |
| --- | --- |
| `npm.cmd --prefix frontend run test:e2e` | 4 passed. Covered invitation creation, PNG/PDF, ceremonies, sharing, RSVP, ownership, English and Hindi, keyboard navigation, Back and Forward, history remount and reload, no polling on Overview, a completed render and a separate cancellation. A second invitation for the same event showed separate video history. |
| `npm.cmd exec -- playwright test --config playwright.production.config.ts` from `frontend` | 2 passed. Covered the Spring-served deep link, sign-in redirect, anonymous API rejection, packaged assets, opening the storyboard and playback of the completed job. |

The test submitted a Royal Palace video with the Hindi storyboard and Palace Dusk music. While it was active, the browser navigated to Overview and observed no further history polls. Returning immediately retrieved the same job ID, with a single submission recorded. After a refresh and sign-in, Chromium played and downloaded that job. Anonymous video content returned HTTP 401 and the owner received HTTP 206 for a byte-range request.

The downloaded [MP4](../target/cinematic-studio/invitemagic-video.mp4) is 27.500 seconds and 5,939,135 bytes. FFprobe measured 825 H.264 High frames at 1080 × 1920 and 30 fps with AAC-LC audio. FFmpeg decoded both streams fully with exit code 0. [FFprobe details](../target/cinematic-studio/ffprobe.json)

## Screenshots

The captures are from Chromium with a synthetic invitation. Mobile images show the full Studio page.

| Interface | Desktop | Mobile |
| --- | --- | --- |
| English | [1280 × 720](samples/cinematic-studio/studio-desktop-en.png) | [390 px wide](samples/cinematic-studio/studio-mobile-en.png) |
| Hindi | [1280 × 900](samples/cinematic-studio/studio-desktop-hi.png) | [360 px wide](samples/cinematic-studio/studio-mobile-hi.png) |

![English desktop Cinematic Studio showing the invitation heading, selected Studio link, and storyboard controls](samples/cinematic-studio/studio-desktop-en.png)
