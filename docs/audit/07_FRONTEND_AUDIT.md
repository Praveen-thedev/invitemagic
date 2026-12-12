# Frontend architecture and performance

The application uses React Router routes with an in-memory bearer session and a central fetch wrapper. TanStack Query holds server DTOs. English/Hindi use shared locale messages and localized backend errors. Studio serializes draft saves in a promise chain, debounces edits, uses revision conflicts and flushes before approval. The detail view and cinematic tab retain distinct routes. The microsite editor pins private preview fingerprints and opt-in publication. On the payment branch, checkout is route-scoped and starts the official script only after payment initiation. A simulated browser flow from that branch's earlier report is not actual merchant acceptance.

| Area | Evidence and next improvement |
| --- | --- |
| Bundle | The SPA eagerly imports almost every route family in `App.tsx`. JS is about half a megabyte before compression. Measure mobile parse/interactive time and split expensive feature routes only after both static serving paths accept generated chunks and CSP. |
| Rendering and memory | Storyboard and photo components manage cancellation and revoke object URLs. Private films download to a bounded blob for bearer access. A large file may still be expensive on mobile. Compare actual near-cap playback memory before replacing with a scoped delivery design. |
| State and recovery | Studio and public website editor deliberately use distinct persisted revisions. Refresh prompts for sign-in, then returns to the saved route; in-memory edits need navigation guards. Keep failure and recovery tests for double clicks, tab changes, expired review and delayed responses. |
| API client | Generic typed fetch, locale, bearer injection and expense-specific content guards are centralized. Avoid becoming a compatibility layer for duplicate endpoints. Query keys and owner session resets must remain consistent. |
| Accessibility | Keyboard-friendly controls, localized error/status text and responsive UI tested in the existing browser suite. A WCAG/screen-reader review, payment widget and very narrow-device focus order remain unverified. |
| Styles and archive | Shared CSS plus feature-scoped CSS. Legacy prototype intentionally retained; no static CSS or translation slated for deletion. Generated bundle parity must be checked for Spring and Nginx after any source changes. |
| Fonts and images | Versioned website fonts are served by Spring at runtime. Local catalog imagery, preview bounds and art version pinning should remain intact. Vite warnings for those URLs reflect runtime routing. Test both deployment paths. |

[Fresh Vite build](../../target/audit-restart/frontend-build.log) · [Unit UI results](../../target/audit-restart/vitest.log) · [Playwright](../../target/audit-restart/playwright-spring.log)
