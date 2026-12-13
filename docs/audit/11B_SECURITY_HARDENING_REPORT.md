# Task 11B · Security and ingress hardening

**Decision. Accepted for local Task 11B verification. Production release remains No-Go pending the Linux/TLS, symlink and merchant gates below.**

## Baseline and scope

The approved branch is `fix/production-security-hardening` in `D:\Projects\invitemagic-security-11b`. Its parent baseline is the verified Task 11A commit `4189d0a9a75c8e83759a514d885f98df0acf90cc`. The developer checkout at `D:\Projects\invitemagic` retains its original 15 staged paths with the same binary staged-patch SHA-256. Task 11B is an uncommitted change set. V001–V010 and the existing payment, asset and rendering state machines retain their Task 11A definitions.

## Findings and behavior

| Finding | Root cause and previous behavior | Hardened behavior |
| --- | --- | --- |
| IM-A01 | Auth, billing, RSVP, Studio, cinematic and template throttles keyed requests on the TCP peer. All users whose requests arrived through one Nginx instance could share a client budget. | Spring uses one private IP header only for rate limiting and only when the socket peer matches a configured exact proxy IP. Nginx replaces that header and drops generic inbound forwarding headers. Each resolved client has its existing quota. Direct mode retains the socket identity. |
| IM-A02 | The bundled Nginx enforced 3 MiB before the authorized Studio photo API could apply its 10 MiB decoder contract. | The exact Studio photo upload path has a 10 MiB body ceiling. On that path, methods with no body contract reject bodies. Other locations retain 3 MiB. Existing ownership, consent, image format, CRC, decode, dimensions, pixels and storage checks still run in Spring. |
| IM-SEC02 | Static Spring and Nginx SPA documents had no general CSP. Checkout allowed the provider on a direct load, while the normal React navigation stayed in its initial document. | Both servers apply a restrictive app-shell policy with the existing Razorpay origins, along with stricter token guest and public wedding policies. Navigation from a guest document into the app reloads the destination document and obtains its policy. |
| Log redaction | A running Spring MVC exception resolver produced validation warnings containing rejected input details. Application handlers returned redacted errors independently. | The narrow exception-resolver logger is off. The existing sanitized application security events remain available. Token-bearing Nginx paths suppress request-line error logging as well as access logging. |

## Trusted proxy architecture

Production traffic goes through the approved HTTPS ingress and private frontend Nginx to Spring. Keep the Spring application port off public listeners and management on container loopback. When Nginx receives direct connections, its socket peer supplies the client address. An optional, separately mounted Real IP snippet can name trusted TLS hops. The public terminator must replace incoming forwarding chains, and only trusted internal hops may extend them. Nginx passes one IP in `X-InviteMagic-Client-IP` and strips `Forwarded`, `X-Real-IP` and supported `X-Forwarded-*` headers.

Set `INVITEMAGIC_TRUSTED_PROXY_ADDRESSES` to at most 16 exact IPv4 or IPv6 frontend peer addresses. The list defaults to empty for direct development. Startup rejects duplicate addresses, invalid literals, prefixes, hostnames, wildcards and any Spring forwarding strategy other than `none`. For a trusted peer, missing, malformed or repeated private headers fall back to that peer's budget. IPv4-mapped IPv6 and equivalent numeric address representations are canonicalized in proxy mode. The resolver does no DNS lookups. Authentication, ownership and management authorization continue to use the existing controls, with management still checking the actual socket peer.

The patch reuses one identity resolver while keeping each limiter's bounded map, per-route quotas, RSVP token budgeting and workload admission. Proxy mode adds bounded literal parsing on each resolution. Direct mode bypasses header parsing. No production latency or load improvement is inferred from the local fixtures.

## Photo intake and capacity

`POST /api/v1/studio/drafts/{UUID}/photos` consumes a raw PNG or JPEG body and requires the existing authenticated draft authorization, idempotency and consent. Nginx matches only the UUID-scoped path and keeps the 3 MiB general ceiling. Its 10 MiB limit matches the maximum 10,485,760 bytes in the decoder. The listing GET still works without a body. Other ingress hops must explicitly allow the same scoped contract.

Nginx buffers photo bodies and can reject queue pressure before Spring reads them. The edge allows four pending requests per resolved client and 16 per instance, with a 128 KiB body buffer per request. At full occupancy, up to approximately 160 MiB of photo request body storage may be needed, plus unrelated buffering and filesystem overhead. Provision at least 256 MiB of private writable temporary capacity per edge and monitor free bytes and inodes. Spring retains its separate two-processor decode semaphore. Unauthorized requests may incur edge buffering up to those bounds before Spring returns the access error.

## Browser policy matrix

All document policies use `default-src 'none'`, `object-src 'none'`, `base-uri 'none'`, `frame-ancestors 'none'` and `form-action 'self'`. Script policies use neither unrestricted inline script execution nor evaluation.

| Document | Effective policy |
| --- | --- |
| App and checkout shell | Same-origin script, style, fonts and API, same-origin and blob media, blob PDF frames, and the existing exact checkout and API Razorpay origins for their required script, frame and connection directives. Images support same-origin, data and blob. Both direct and client-side checkout use this document policy. |
| Token guest and share documents | Same-origin script, style, fonts and API, blob images and frames, no provider origins, no-referrer, no-store and noindex. App links from this document request a new document. |
| Public wedding documents | Existing strict self-only resource and media policy with the explicit object restriction added. Public status, media and RSVP still flow through Spring, including when Nginx is the ingress. |
| Transport and response headers | Both servers use no-referrer, nosniff and a Permissions-Policy denying camera, microphone, geolocation and USB. HSTS is owned by the approved HTTPS terminator. Internal HTTP and local development omit HSTS. |

Use report-only validation in an approved synthetic HTTPS merchant staging environment before enabling a provider policy change. Review browser violations by directive and origin without keeping full token-bearing URLs. Simulated checkout exercises the app, CSP and callback paths with controlled provider code. Actual merchant test mode remains a distinct acceptance requirement. [Razorpay Standard Checkout](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/)

## Changed files

| Area | Files |
| --- | --- |
| Spring policy and ingress identity | `ClientAddress.java`, `DocumentSecurityHeaders.java`, `AuthRequestFilter.java`, `SecurityConfiguration.java`, `HomeController.java`, `PreviewConfiguration.java`, `PreviewRateLimiter.java`, `application.properties` |
| Nginx and deployment | `frontend/nginx.conf`, `frontend/nginx-backend.conf`, `frontend/nginx-headers.conf`, `frontend/Dockerfile`, `.env.example`, `scripts/ci/backend.sh`, `docs/INVITEMAGIC_DEPLOYMENT_RUNBOOK.md` |
| Frontend | `frontend/src/app/App.tsx` and rebuilt Spring-served `app.js`. The generated CSS and HTML matched the baseline after newline normalization. |
| Regression tests | `ClientAddressTests.java`, `AuthRequestFilterTests.java`, `PreviewRateLimiterTests.java`, `frontend/e2e/ingress.spec.ts`, `frontend/e2e/security-headers.spec.ts`, `frontend/playwright.production.config.ts` |
| Audit | This report and the status addendum in `09_REMEDIATION_BACKLOG.md`. Original finding descriptions are retained. |

## Verification

The local environment used Java 25, MySQL 8.4.11, Node 24, Chromium and FFmpeg/FFprobe 9.1 with native disposable MySQL, randomized synthetic actors, and isolated storage. Genuine Nginx 1.30.9 ran on Windows with an inner frontend and another loopback listener emulating the trusted outer hop. The fixture substituted Windows paths, loopback listeners and a literal backend endpoint for the Docker resolver. The repository's routing, request sizing, forwarding, connection budgets and security headers ran on the actual Nginx engine. The Linux Docker image and production TLS ingress are separate gates. [Nginx Windows distribution](https://nginx.org/en/docs/windows.html)

Tests include exact independent per-IP rejection and acceptance across direct, single-hop and two-hop traffic, protected photo normalization and anonymous/cross-owner denial, request sizes immediately below, at and above 3 MiB and 10 MiB, rejection on unrelated methods and invalid routes, two simultaneous valid decoder inputs, and per-client and global buffering saturation. Browser checks cover direct, SPA, guest and unpublished wedding headers, denial of inline scripts, guest-to-app navigation, test checkout cancellation/reload/capture and real wedding media. The existing backend suite exercises JWT validity, cross-owner access, invite/share authorization, microsite publication and revocation, payment signatures over exact bodies, reconciliation, project-scoped entitlements, path validation, Flyway and isolated storage restore.

Two early runs found issues in verification. The initial resolver collapsed different synthetic mock peers in direct mode and caused seven auth/preview failures. Retaining the container’s identity in direct mode fixed those failures. A separate checkout attempt hit the 15-second Playwright locator timeout while parallel media work was active. The failure snapshot showed the expected Studio review button after the timeout. The repeat passed with the existing timeouts. The redaction negative control independently confirmed that the old real-server logger behavior emitted the synthetic rejected password and that the HTTP response stayed redacted. With the new setting, the same test passed for both the response and the log.

### Test results

| Check | Result |
| --- | --- |
| Maven | Complete `verify` passed with 194 passes, zero failures or errors and three skips across 197 reported tests. The opt-in collection case passed separately. Windows skipped `ReliableGenerationTests#symlinkedOutputCannotBePublished` and `LocalAssetStoreTests#symlinkEscapeIsRejected`. The suite included security, billing, Flyway, storage restore, concurrency and enabled native FFmpeg tests. |
| Frontend | The locked install, frontend lint, 49 Vitest tests, the TypeScript/Vite build and the Spring asset publish build passed. The existing bundle-size and runtime font URL notices remain. |
| Asset and migration parity | Vite output, Spring resources and the packaged JAR match after CRLF normalization. Each JAR entry matches its Spring resource byte for byte. V001–V010 match the Task 11A baseline, the candidate and the tested JAR byte for byte. |
| Browser through Nginx | Six Chromium scenarios passed against real Nginx 1.30.9, including simulated Razorpay checkout, spoofing and quotas, queue saturation, photo boundaries, redaction and CSP. Four requests from one fixture client were admitted, its fifth returned 429 and a separate client was rejected when all 16 slots were reserved. No body files remained in the Windows fixture after the tests. |
| Browser through Spring and Vite | Four Vite scenarios and eleven packaged Spring scenarios passed. The packaged run skipped five gateway- or ingress-only cases, all of which ran and passed on the dedicated Nginx fixture. |
| Browser media | Four 1080×1350 PNGs decoded, five PDFs opened and rasterized in PDFBox, and six 1080×1920 H.264 MP4s decoded fully with FFmpeg. The 22.9-second Studio sample carried AAC. The other browser films were silent and lasted 18.5 seconds. |
| Premium encoding | The opt-in benchmark completed one test with 10 real samples decoded at full resolution across the five families in English and Hindi. Its elapsed test time was 464.9 seconds, with shared workstation contention. |
| Docker and symlink cases | The Linux script passed a Bash syntax check. Docker smoke and the two native symlink assertions remain unverified on this Windows workstation. |

### Reproduce and review evidence

From the verified disposable source copy at `D:\Projects\invitemagic\target\release-11b\source`, run:

```powershell
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe).Source
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ../verify-maven-final.ps1 -Port 13371
.\mvnw.cmd -o -B -ntp -DskipTests package dependency:build-classpath '-Dmdep.outputFile=target/release-classpath.txt'
Push-Location frontend
npm.cmd ci --offline --no-audit --no-fund
npm.cmd run lint
npm.cmd run test
npm.cmd run build
npm.cmd run build:backend
Pop-Location
powershell.exe -NoProfile -ExecutionPolicy Bypass -File target/legacy-browser/verify-latest.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File target/edge-browser/verify.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File target/verify-media.ps1
$sampleRoot = (New-Item -Force -ItemType Directory target/premium-samples).FullName
.\mvnw.cmd -o -B -ntp '-Dtest=PremiumCollectionTests#encodesAndFullyDecodesSelectedCollectionSamples' "-Dpremium.samples=$sampleRoot" '-Dvideo.requireEncoder=true' test
```

The Windows edge runner uses the official download under `target/release-11b/nginx`. Its ZIP SHA-256 is `DB2ABD0F1A9FCEE92A07ECAEB929A721FE40EFE1171EA8CECB3317297791559A`. The Linux Docker smoke entry point remains `bash scripts/ci/backend.sh` in the authorized CI environment.

[Maven verification](../../../invitemagic/target/release-11b/source/target/task11b-final.log) · [Asset and migration parity](../../../invitemagic/target/release-11b/source/target/parity-final.log) · [Spring Playwright](../../../invitemagic/target/release-11b/source/target/legacy-browser/playwright-spring-latest.log) · [Nginx Playwright](../../../invitemagic/target/release-11b/source/target/edge-browser/runner-latest.log) · [Redaction negative control](../../../invitemagic/target/release-11b/source/target/edge-browser/playwright-redaction-baseline.log) · [Browser outputs](../../../invitemagic/target/release-11b/source/target/legacy-browser/results-latest) · [Media decode evidence](../../../invitemagic/target/release-11b/source/target/media-evidence.log) · [Premium samples](../../../invitemagic/target/release-11b/source/target/premium-samples)

## Production configuration and rollback

Use the [deployment runbook](../INVITEMAGIC_DEPLOYMENT_RUNBOOK.md) for proxy peer binding, the exact photo cap, temp volume, secure header ownership and token log redaction. Validate the selected Nginx build and both levels of ingress, including trusted IPs, HSTS and CSP on the real HTTPS hostname. If rollback is necessary, pair the previous compatible Spring artifact and previous frontend edge configuration. Remove only the Task 11B-specific proxy settings as part of that paired rollback. Task 11A is the local rollback point. Coordinate checkout and retention controls if operating a deployed environment. No SQL down migration is required.

Docker and WSL were unavailable on the workstation. The two Windows symlink assertions could not execute with the current token because native symlink creation is unavailable to this user. The tests remain intact. An approved Linux runner is required to close those gaps. Production TLS, network policies, upstream redaction, resource sizing under concurrent real workloads and merchant sandbox behavior remain release gates.

| Finding | Acceptance |
| --- | --- |
| IM-A01 | Locally accepted for Spring and real Nginx. Confirm the private production peer list and HTTPS topology before deployment. |
| IM-A02 | Locally accepted through real Nginx. Verify the outer ingress route limit and the Linux temporary volume before deployment. |
| IM-SEC02 | Locally accepted for both static serving paths and simulated checkout. Verify the HTTPS edge headers and real merchant test checkout separately. |
