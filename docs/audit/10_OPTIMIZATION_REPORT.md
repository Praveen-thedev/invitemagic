# Implemented hardening and verification

## Change scope

The audit started clean on `refactor/production-hardening` at `583585e`. Read-only discovery and static review preceded the [defect register](02_BUG_REGISTER.md) and [approval backlog](09_REMEDIATION_BACKLOG.md). Only the two low-risk entries were applied.

| ID | Files | What changed | Behavior and rollback |
| --- | --- | --- | --- |
| IM-A03 | `TemplatePreviewService.java`, `TemplatePreviewServiceTests.java`, `PreviewPerformanceIntegrationTests.java` | Reused the already validated code on the standard thumbnail fallback. One shared helper owns the existing public preview semaphore, key and transcode. The thumbnail entry point explicitly suspends caller transactions while preparing/loading the image. | Confirmed one active validation before render/cache, cache hit reuse and rejection after deactivation. The normal preview path still acquires its permit before catalog lookup, and bundled premium thumbnails retain their separate bounded path. To roll back, restore this scoped service/test diff after approving the previous artifact. |
| IM-A04 | `application.properties` | Corrected the generation migration comment to refer to the Flyway-managed schema. | Runtime configuration and historical migrations retain their values and bytes. Revert the comment independently if needed. |

No tracked files, dependencies, translations, API routes or historical migrations were removed. Rendering pixels, frontend bundles and authorization limits were preserved. Payment source on the separate branch was read and run in an isolated snapshot. No branch was merged.

## Before and after

| Measure | Before | After |
| --- | ---: | ---: |
| Active catalog lookups in one successful standard-thumbnail request | 2 | 1 |
| Active catalog lookups over two consecutive standard-thumbnail requests | 4 | 2 |
| Transcodes across the repeated requests with identical source | 1 | 1 |
| Public thumbnail PNG | HTTP 200 and SHA-256 `AC4F64CC762D7297AC4CC1186B1662634C424146342367E3F26030295EBE8F1C` | Same status and digest on the rebuilt package |
| Packaged JAR | 74,479,978 bytes | 74,480,224 bytes |
| Deactivation contract | Active check on every request | Active check on every request; a now-inactive entry is rejected even with warm bytes |

The count is from Mockito interaction assertions against the catalog service before and after. The repository implementation maps that active lookup to the template query. No whole-endpoint latency or throughput improvement is extrapolated. The benchmark SLO, cache limits and transcode quality were not adjusted. [Before HTTP artifact](../../target/audit-restart/thumbnail-baseline-http.log) · [After HTTP artifact](../../target/audit-restart/browser-after.log)

## Verification commands

Local Windows runners in `target/audit-restart` provision separate disposable MySQL databases, verify data directory identity and keep assets under the fixture. Full Maven runs copied source and docs to clean target subdirectories. The representative commands below use the repository root.

```powershell
Set-Location D:\Projects\invitemagic
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
.\mvnw.cmd -o -B -ntp dependency:tree '-DoutputFile=target/audit-restart/maven-tree.txt'
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe).Source
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\audit-restart\backend.ps1 -Port 13351
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\audit-restart\backend-after.ps1 -Port 13354
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\audit-restart\browser.ps1
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\audit-restart\after-browser-verified.ps1
```

The before snapshot is clean `HEAD`, from before the patch. Its focused reproduction adds only the new assertion in an ignored copy. Production browser uses the packaged app and real video tools. The payment snapshot was exported with `git archive feat/Payment-monitization`. Its full report remains branch-specific. When rerunning the audit on another machine, provision a new fixture using `scripts/ci/backend.sh` on a Docker-enabled host and run the frontend scripts in `frontend/package.json`. Browser flags and prepared fixture steps are in the local runners. No shared customer database is needed.

## Observed verification and test quality

| Check | Observation |
| --- | --- |
| Deliberately failing baseline for IM-A03 | One failure, expected one active lookup, observed two. [Baseline](../../target/audit-restart/thumbnail-before.log) |
| Targeted cache and preview tests after fix | 8 passed, including one lookup per request and cache use/deactivation. [Targeted result](../../target/audit-restart/thumbnail-after.log) |
| Full Maven baseline | 184 discovered, 181 passed, 3 skipped. Native FFmpeg, schema, storage restore and concurrency covered. [Baseline Maven](../../target/audit-restart-before.log) |
| Full Maven after | 186 discovered, 183 passed, 3 skipped, 0 failures. The full run took 9 min 45 s versus 9 min 55 s before, in shared-host runs. Both passed native FFmpeg, the Flyway chain, storage restore and six-caller preview coalescing. The new thumbnail transaction test passed. [Post-change Maven](../../target/audit-restart-after.log) |
| Frontend | ESLint and production TypeScript/Vite build passed. Vitest 49 passed across nine files. [Lint](../../target/audit-restart/lint.log) · [Vitest](../../target/audit-restart/vitest.log) · [Build](../../target/audit-restart/frontend-build.log) |
| Browser baseline | 4 Vite and 10 packaged Chromium scenarios passed against real Spring and MySQL. Covers authentication, ownership, guest/RSVP, Studio, catalog, real video, photos and website publication/revocation. [Vite](../../target/audit-restart/playwright-vite.log) · [Packaged](../../target/audit-restart/playwright-spring.log) |
| Browser after | All 4 Vite and 10 packaged Chromium scenarios passed with the complete fixture setup. [Vite](../../target/audit-restart/playwright-vite-after-verified.log) · [Packaged](../../target/audit-restart/playwright-spring-after-verified.log) · [Harness](../../target/audit-restart/browser-after-verified.log) |
| Payment revision | Billing, signature and Flyway suite 18 passed. Fresh Chromium fake-gateway cancellation, verify and paid generation passed. [Backend tests](../../target/audit-restart/payment-source/target/payments-fresh.log) · [Simulated browser](../../target/audit-restart/payment-browser.log) |
| Media integrity | FFprobe identified the three synthetic outputs as H.264, 1080×1920, 30 fps and 18.5 seconds. FFmpeg fully decoded all three successfully. [Native media validation](../../target/audit-restart/ffmpeg-verified.log) |

The existing suite mixes real MySQL, media and browser workflows with narrow mocked unit assertions. The overlap of cache-only coalescing and MVC concurrency tests serves distinct goals. Fixed timeouts can produce host-contention flakiness, so reported tests keep their original thresholds. Payment fixtures can exercise Java and UI contracts but substitute for the provider's network behavior. The existing restoration exercises authorized references and selected artifacts. It needs Studio/photo and payment coverage for a production RPO/RTO claim. See [production gates](08_PRODUCTION_READINESS.md).

The first post-change browser runner omitted the Vite seeding step. The packaged cinematic playback test then failed because it expects a completed job on the shared invitation. The repeat restores the original order of execution. No assertions, timeouts or media settings were changed. See IM-R07. Some fixture helper output names mention a previous release or restart. In these audit browser invocations they verify data in the same Spring instance, so they are not independent old-binary or crash-restart evidence. [Initial after-browser result](../../target/audit-restart/playwright-spring-after.log)

Skip reasons on Windows are two unprivileged symlink tests and an opt-in benchmark that requires an output directory. Docker, hosted advisory checks, and actual Razorpay merchant test acceptance are external gates. No coverage percentage is claimed without instrumentation.
