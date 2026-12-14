# Task 11A · Release integration and baseline stabilization

**Decision. Task 11A integration accepted for the local release baseline. Production release remains No-Go.** The dedicated worktree contains the approved patch on the combined Task 8 and Task 9 baseline. The regression suites found no failing candidate tests. Two platform-dependent symlink tests and the external production gates listed below remain open.

## Git baseline and changes to carry forward

| Ref or snapshot | Verified revision | Interpretation |
| --- | --- | --- |
| Checked-out `refactor/production-hardening` | `583585e9fc10ec3a98850541235d2f8dd907bd5c` | Task 8 merge with V001–V009 in the commit |
| `feat/Payment-monitization` and locally recorded `origin/feat/Payment-monitization` | `1fa2a8f71da6b984c6245bd76f1b10e0bc5dfc82` | Actual Task 9 payment source |
| `feat/payments-monetization` | `583585e9fc10ec3a98850541235d2f8dd907bd5c` | Similarly named ref still at Task 8 |
| `main` and locally recorded `origin/main` | `b88c5503644d056e564ece8be273dcb059b8fd91` | PR #24. Parents are `583585e` and `1fa2a8f`. It already integrates Task 9 and has the same tree as the payment feature revision. |

At preflight, the checked-out committed history was zero commits ahead and two behind `main`. The only registered worktree was `D:\Projects\invitemagic`. The **15 staged paths** comprised the eleven audit reports, the preview service, its two regression test files, and shared application properties. This report was the sole untracked path. The original branch and all staged content remain in place.

| Scope | Observed overlap and proposed treatment |
| --- | --- |
| Audit reports `00`–`10` | All eleven are staged locally and absent on `main`. Copy them via the scoped patch, preserving their historical evidence. |
| IM-A03 | Carry `TemplatePreviewService.java`, `TemplatePreviewServiceTests.java` and `PreviewPerformanceIntegrationTests.java`. No committed overlap with Task 9 on these three paths. |
| IM-A04 | `application.properties` is the only path that overlaps the Task 9 delta. `main` already has the exact staged comment correction and adds the billing settings block. Keep the version on `main` byte for byte. |
| Expected conflicts | A check-only application of the 14-path patch to a clean archive of `b88c550` succeeded for every path. A reverse check of the one-hunk property patch confirmed that its change is already present. No conflict resolution or Git merge is needed. |

The payment delta from Task 8 comprises **50 paths**. The selected base has the billing module, Studio checkout adapter, owner routes and security filters, test gateway and regression fixtures, V010, frontend checkout/history sources and localization, Spring static assets, checkout CSP, and application/env bindings for test credentials and external package configuration. No required implementation file is missing from that base. Merchant test credentials, approved package prices and operator configuration are deployment inputs. The source contains placeholders and retains disabled billing defaults.

## Migration compatibility and customer access

- V001–V009 match the Task 8 revision byte for byte in Git. `V010__project_payments.sql` is the only new file in the active `db/migration` location. The similarly numbered guest script lives under the separate legacy manual path. V010 adds flags with `FALSE` defaults to the existing draft/invitation tables, a nullable project reference, and six billing ledger/grant tables. Preflight inspected the SQL and prior disposable-MySQL evidence. No migrations were applied in this phase.
- The release needs V010 available even with checkout disabled. Access checks read the new scope columns before determining grandfathered access. Keep runtime Flyway policy intact. Run a freshly tracked V001–V010 install, and a separate tracked V009 fixture upgraded by exactly one migration. Validate and repeat migrate as a no-op. Capture history, synthetic data checksums, artifact keys and active publication state before and after.
- Existing drafts and invitations retain access with `billing_required=FALSE`, subject to the original owner and sharing checks. With enforcement enabled, newly created Studio drafts carry the persisted purchase requirement. Preview and editing remain available per existing workflow rules, while finalization checks the selected grant set. In the direct legacy creation flow, enforcement still permits standard cards and gates premium designs. Restricted invitations without a Studio project receive the card capability only.
- The server derives required capabilities. A standard purchase covers PNG/PDF, Premium adds premium templates and video, and Royal adds supported personalization, website publishing and RSVP. Website and RSVP grants expire per the purchased hosting duration. The stored flags and active grants govern project access, including during a checkout pause. A verified capture is required for grants. Payment retries and artifact generation have independent idempotency.

These are source-level policy checks, supported by separate component tests. Combined scenarios must exercise both policy modes and verify that unpublished, expired or cross-owner resources remain inaccessible.

## Frontend parity

I rebuilt the archived payment-bearing `main` snapshot using the installed frontend dependencies and ran the TypeScript/Vite production build. All three generated files match the Spring-served assets after CRLF-to-LF normalization. Raw file hashes differ due to line endings. A clean lockfile reinstall was outside this preflight.

| Asset | Vite bytes | Checked-in bytes | SHA-256 after line-ending normalization |
| --- | ---: | ---: | --- |
| `app.js` | 530,571 | 530,581 | `e25ebe9d66989259a358242e878c58ed4fdeddfd6fb4372771ecb9e1d54f1f00` |
| `app.css` | 30,524 | 30,525 | `b5358b7a95943ca02df76618510107aade1917c07b636d00e89fe853b7d08b44` |
| `index.html` | 555 | 557 | `adc45d7321e460759c95fba41c01b3b99e021c7317a44210b6e7a5b33b93d505` |

The Vite runtime font URL and bundle-size warnings remain. The approved plan called for a clean install, normalized asset comparison and JAR inspection, with generated newline-only changes excluded from the patch. [Preflight parity evidence](../../../invitemagic/target/task11a-preflight/parity.log) · [Preflight build output](../../../invitemagic/target/task11a-preflight/vite.log)

## Approved Git plan from preflight

Create `release/task-11a-baseline` from the pinned `main` merge revision in a **separate worktree**. The proposed path is `D:\Projects\invitemagic-release-11a`, which needs write access outside the current repository. Worktree registration needs write access to Git metadata. Recheck both permissions at execution time. Keep the original checkout and its index untouched. Stop if either destination exists, the refs or staged scope have changed, or an apply check fails. Do not stash the original index or reapply the payment commit.

```powershell
Set-Location D:\Projects\invitemagic
git status --short --branch
git diff --cached --check
git rev-parse HEAD main

$base = 'b88c5503644d056e564ece8be273dcb059b8fd91'
$candidate = 'D:\Projects\invitemagic-release-11a'
$branch = 'release/task-11a-baseline'
$patch = Join-Path (Resolve-Path target/task11a-preflight).Path 'approved-audit.patch'
if ((git rev-parse HEAD) -ne '583585e9fc10ec3a98850541235d2f8dd907bd5c') { throw 'Audit ref changed' }
if ((git rev-parse main) -ne $base) { throw 'Main ref changed' }
if ((Test-Path -LiteralPath $candidate) -or (git branch --list $branch)) { throw 'Candidate already exists' }
git diff --cached --binary "--output=$patch" -- docs/audit `
  src/main/java/com/invitemagic/template/TemplatePreviewService.java `
  src/test/java/com/invitemagic/template/PreviewPerformanceIntegrationTests.java `
  src/test/java/com/invitemagic/template/TemplatePreviewServiceTests.java
if ($LASTEXITCODE) { throw 'Cannot export staged changes' }
if ((Get-FileHash -LiteralPath $patch).Hash -ne 'D1A4A3620859D83E64C68AD12E4DF2E866D5EA479705A515D7D9B3B3853A51DA') { throw 'Staged patch changed' }
git worktree add -b $branch $candidate $base
if ($LASTEXITCODE) { throw 'Cannot create release worktree' }
git -C $candidate apply --check $patch
if ($LASTEXITCODE) { throw 'Candidate apply check failed' }
git -C $candidate apply $patch
if ($LASTEXITCODE) { throw 'Candidate apply failed' }
git -C $candidate diff --check
git -C $candidate status --short --branch
```

Then verify the three Java edits and eleven copied reports against the original staged scope. Confirm the IM-A04 comment is inherited in `application.properties`, historical migrations and static assets match the base, and the original index still has the same staged paths and content. Keep the candidate uncommitted and record the test evidence in this report. No checkout changes, worktree creation, merge, commit, push or deployment were executed during preflight.

## Combined release regression matrix

All cases use disposable MySQL, isolated file roots, synthetic customers and a scoped test gateway. Preserve existing default ports, secret controls and customer data. Never point test tools at a normal development or production schema.

| Gate | Scope and expected result |
| --- | --- |
| Maven, migration and storage | Run the complete Maven `verify` with real FFmpeg/FFprobe and a guarded fixture. Check clean V001–V010 installs, exact V009 → V010, repeat validation, no checksum drift, existing draft/portrait/renderer access, and immutable published references. Run existing storage-restore tests and record the coverage gap for photo and payment state. |
| Frontend and packaging | Run `npm ci`, lint, Vitest, TypeScript/Vite build and normalized parity for both serving paths. Confirm the production JAR contains one active V010 and only the production gateway. Use the fresh bundle on EN/HI desktop/mobile checkout and Studio. |
| Combined owner and authorization | Exercise grandfathered vs purchase-scoped drafts with enforcement off, on, and checkout paused. Check protected finalization, owner-scoped orders, card and video downloads, expiry, cross-customer denial, public share authorization and unpublish revocation. Test the direct legacy standard-card path. |
| Payment and security | Run billing integration, settings, and owner/HTTP regressions. Rehearse pending, wrong amount/currency/association, callback/webhook replay, concurrent creation, duplicate capture, retry, delayed reconciliation and grant expiry. Fake checkout exercises cancellation, reload and exactly one capture/settlement. Real merchant acceptance remains a separate gate. |
| Browser and real media | Run the Vite suite before packaged Playwright so the shared invitation has completed film history. Verify the new thumbnail against IM-A03, check personalized PNG/PDF/MP4 and approved site media, then run FFprobe and full FFmpeg decode on synthetic exports. |
| Cross-feature acceptance | Use a synthesized Royal capture for a supported personalized combined draft. Confirm the correct grant scope, private asset ownership, card publication followed by video enqueue, browser playback, microsite publication/revocation and RSVP expiry. Interrupt after payment but before generation and verify resume using the same order and operation. Test below-tier attempts denied without consuming a valid grant. |
| Environment evidence | Verify Docker health and trusted ingress, public and checkout CSP, host and forwarding behavior, dependency advisory scan, backup scope and rollback using the reviewed deployment environment. Record availability and skips separately from local passes. |

Preflight used prior, separate evidence for Task 8 plus the audit changes and for Task 9. The results below come from the integrated candidate. [Prior audit verification](10_OPTIMIZATION_REPORT.md)

## Risks identified during preflight

- The separate Task 8 and payment test runs left the combined purchase-policy and legacy compatibility cases to this release verification.
- Grant transitions can affect regeneration, video admission, downloads, public publication and RSVP even when checkout is paused. Older binaries may ignore billing enforcement. Do not downgrade to a Task 8 writer while paid projects can be mutated. Preserve ledger rows and immutable versions for an approved rollback.
- Existing restore tests do not cover the complete Studio/photos/ledger recovery set. Trial a coordinated metadata and private-volume restore, verify pinned asset hashes and provider/order mappings, and measure RPO/RTO before launch.
- Real Razorpay test credentials, a reachable signed HTTPS webhook, reconciliation ownership, pricing approval, and refund/dispute operation remain release gates. Live payments stay disabled.
- Docker, trusted edge/client-IP limits, the upload-size mismatch, checkout CSP through both SPA and direct navigation, fresh dependency advisories, and production capacity remain separate readiness items. [Readiness gates](08_PRODUCTION_READINESS.md) · [Remediation backlog](09_REMEDIATION_BACKLOG.md)

## Approved execution

| Item | Actual result |
| --- | --- |
| Source refs | `refactor/production-hardening` remained at `583585e9fc10ec3a98850541235d2f8dd907bd5c`. `main` and local `origin/main` were `b88c5503644d056e564ece8be273dcb059b8fd91`. The payment ref remained `1fa2a8f71da6b984c6245bd76f1b10e0bc5dfc82`, already a parent of the baseline. |
| Approved patch | 14 paths, SHA-256 `D1A4A3620859D83E64C68AD12E4DF2E866D5EA479705A515D7D9B3B3853A51DA`. Git checked applicability before applying. The reverse check and diff whitespace check passed afterward. Zero conflicts or overlapping hunks required resolution. |
| Candidate | Ran `git worktree add -b release/task-11a-baseline D:\Projects\invitemagic-release-11a b88c5503644d056e564ece8be273dcb059b8fd91`, then `git apply --check` and `git apply` in that worktree. Final HEAD is the pinned revision. The working tree has three tracked Java edits and 12 untracked reports, including this report. The candidate index is empty. |
| Original index | All 15 staged paths preserved. The full binary staged patch had the same SHA-256 before and after, `81898F6FA405542AF56A7F3B7C1B61DC7F7D1E8A911EFF1DD66502A10528819F`. The only new content in the original checkout is the updated untracked report. |
| Verification copy | Copied 559 candidate files into the ignored `target/release-11a/release-source` directory and checked every SHA-256 against the dedicated worktree before running tests. Supplemental harnesses live under the ignored `target/release-11a` tree. They changed no candidate application source. |
| Base content | `application.properties` matches the pinned baseline and carries IM-A04. The active migration directory, frontend source and checked-in bundles also match that baseline. The branch contains the existing Task 9 integration with no second payment merge. |

The applied code paths are `src/main/java/com/invitemagic/template/TemplatePreviewService.java`, `src/test/java/com/invitemagic/template/PreviewPerformanceIntegrationTests.java` and `src/test/java/com/invitemagic/template/TemplatePreviewServiceTests.java`. The other eleven applied files are the original audit reports `00_EXECUTIVE_SUMMARY.md` through `10_OPTIMIZATION_REPORT.md`, including `01_ARCHITECTURE_AUDIT.md`, `02_BUG_REGISTER.md`, `03_REDUNDANCY_AND_DEAD_CODE.md`, `04_SECURITY_AUDIT.md`, `05_PERFORMANCE_AUDIT.md`, `06_DATABASE_AUDIT.md`, `07_FRONTEND_AUDIT.md`, `08_PRODUCTION_READINESS.md` and `09_REMEDIATION_BACKLOG.md`. No integration commit was created.

## Migration and backend results

Windows used Java 25, MySQL 8.4.11 and FFmpeg/FFprobe 9.1. The runners first checked that their high loopback ports were free and verified the new MySQL process had its expected disposable data directory before issuing DDL. Private assets, application logs and test databases lived under the ignored fixture directories.

- Maven `verify` succeeded in **9m 20s** with **188 passed, zero failures, zero errors and three skipped** across 191 reported tests. This includes 13 Flyway migration tests, the startup migration test, three billing integration tests, two billing settings tests, 20 authentication and authorization tests, storage restore, real encoder and preview regressions. The 8-client preview test observed one render and seven prompt HTTP 503 capacity responses.
- Fresh V001–V010 installations passed on native MySQL 8.4.11. The package contains exactly ten active SQL migrations, each byte-identical to the candidate. V001–V009 were also verified unchanged in Git. The existing missing, duplicate and changed migration rejection tests passed.
- A separate disposable V009 fixture applied nine migrations, retained their recorded checksums, applied exactly V010, validated all ten, and reported zero migrations on the next run. Synthetic customer, wedding, template and invitation IDs, Hindi locale and old asset paths, Studio revision and payload, portrait digest, personalization link, microsite slug and active immutable publication/card reference survived. Existing invitations and drafts had false billing flags and a null invitation project. The new order and grant ledgers were empty.
- A second focused verification passed both the V009 upgrade and payment recovery tests. Recovery captured a synthetic payment, injected an I/O failure in the renderer on the first generation attempt, observed HTTP 503 with the order still paid and the draft still submitting, then resumed the same generation. The request produced PNG and PDF, one invitation, one order, one recorded payment attempt and one durable generation operation with two render attempts. Replaying finalize returned the same invitation.
- The full run skipped the opt-in premium encode benchmark and two symlink assertions. The Windows user could not create unprivileged symbolic links, so `ReliableGenerationTests#symlinkedOutputCannotBePublished` and `LocalAssetStoreTests#symlinkEscapeIsRejected` remain skipped. The benchmark passed in a separate run with its supported flag.

## Frontend, browser and artifact results

| Check | Result |
| --- | --- |
| Clean lockfile install | `npm ci --no-audit --no-fund` installed 232 packages. The initial offline attempt stopped on an uncached `minimatch` tarball. The npm registry retry succeeded without changing the lockfile. |
| Frontend verification | ESLint passed. Vitest passed **49 tests in nine files**. `npm run build` passed TypeScript and Vite. A second clean install and `npm run build:backend` confirmed that the publisher copied all three dist assets byte for byte and preserved the candidate content after newline normalization. Vite reported existing runtime font URL notices and a JavaScript chunk over 500 kB. |
| Bundle parity | Fresh Vite output, checked-in Spring resources and the production JAR agree for `app.js`, `app.css` and `index.html` after CRLF normalization. The checked-in assets and JAR entries also agree byte for byte. Normalized hashes match the table above. The JAR is 74,552,176 bytes with SHA-256 `22EB240C1539DAB681F4B9D63A70BD4F9246218CF177BADCE941EC367E476277`. The production JAR contains the Razorpay gateway and excludes the test gateway and fixture. |
| Browser | Chromium passed **four Vite scenarios, ten packaged scenarios and one separate packaged fake-checkout scenario**. The packaged legacy fixture intentionally skips its fake-only case, which passed on the billing-enabled fixture. Coverage included EN/HI, mobile layouts, owner access, Studio and Cinematic navigation, refresh, playback, downloads, private portrait, share, RSVP and microsite revocation. |
| IM-A03 | Cold and repeated HTTP catalog previews completed. The standard thumbnail is byte-identical to the measured pre-fix image with SHA-256 `AC4F64CC762D7297AC4CC1186B1662634C424146342367E3F26030295EBE8F1C`. |
| Simulated checkout | Browser cancellation and reload retained the order, a fake capture unlocked generation, and the receipt and payment history showed one paid order. Backend cases covered authoritative evidence, signature and webhook checks, concurrent requests, duplicate capture, stale provider observations, reconciliation and below-tier gates. |

The isolated package build took 17.489 seconds. The PowerShell host initially blocked direct execution of the local runner script. A process-only execution policy flag reran the same script successfully. The initial standalone media checker incorrectly required an AAC track for silent samples. The corrected check verified silent clips and required AAC for the music-enabled Studio clip.

### Purchase policy and cross-feature integration

- Under billing enforcement, direct generation accepted the legacy standard card and rejected premium with HTTP 402. A new combined draft could render a private preview. Finalization without payment and an Essential order for the personalized combined draft returned 402. A simulated Royal capture for 55,555 integer paise unlocked only that draft. A second draft for the same owner remained locked, and another customer received 404 for its private photo, PNG and entitlement routes.
- The same Royal project persisted its cropped portrait and pinned a personalized card and video. Replaying finalize kept one invitation and the same video job. The card, PDF and cinematic film downloaded successfully. The linked original portrait remained private after publishing.
- The paid microsite exposed approved card and video, supported a ranged MP4 response, withheld unapproved venue, family text, guest email and photo identifier from public JSON, and recorded a two-person RSVP from a guest-specific link. Unpublishing revoked the page, media and microsite guest lookup, and republishing restored approved assets.
- After a process restart with checkout paused, the same paid receipt, download, published media and RSVP guest lookup remained available. A new order received HTTP 503. Expiring the two synthetic hosting grants through the verified fixture revoked the public page, media and guest lookup, denied new publishing with HTTP 402, and preserved the nonexpiring card and video grants.
- Under the legacy fixture, billing stayed disabled and pre-existing standard, premium, cinematic, personalization, website and RSVP paths passed in Chromium. The populated V009 upgrade separately confirmed the stored grandfathering defaults and the preserved publication and portrait references.

[Cross-feature policy log](../../../invitemagic/target/release-11a/release-source/target/payments-browser/policy.log) · [Paid package and evidence summary](../../../invitemagic/target/release-11a/release-source/target/payments-browser/demo-run-ba9f087c867041a88128a89eb328862a/summary.json)

### Real media

| Sample | PNG bytes | PDF bytes | MP4 bytes | Duration |
| --- | ---: | ---: | ---: | ---: |
| Floral Romance, English | 407,080 | 383,340 | 3,283,846 | 18.5 s |
| Floral Romance, Hindi | 391,535 | 368,366 | 2,960,012 | 18.5 s |
| Black & Gold | 174,415 | 178,727 | 3,121,785 | 18.5 s |
| Royal paid package with Floral Romance artwork | 396,650 | 373,516 | 3,189,332 | 18.5 s |
| Unified Studio with music | — | — | 4,969,315 | 22.9 s |

FFprobe and full FFmpeg decoding verified seven browser/API MP4 downloads, including an approved public microsite video. Each was 1080×1920 H.264 at 30 fps. Six were silent and the Studio export with music had AAC audio. The five downloaded invitation PNGs decoded at 1080×1350. PDFBox opened all six downloaded PDFs, verified one page and rasterized each. The paid cinematic worker reported 25.958 seconds for the checkout-policy run.

The opt-in premium test also encoded, probed and fully decoded ten MP4s across all five premium families in English and Hindi. English specimens were silent and Hindi specimens used AAC. The benchmark took 356.5 seconds, with individual encode times of 28.1–46.5 seconds. Measured film lengths were 22.9–23.0 seconds. [Collection samples and FFprobe JSON](../../../invitemagic/target/release-11a/release-source/target/premium-samples) · [Benchmark log](../../../invitemagic/target/release-11a/release-source/target/premium-real.log)

[Browser artifacts and EN/HI samples](../../../invitemagic/target/release-11a/release-source/target/legacy-browser/results) · [Paid PNG](../../../invitemagic/target/release-11a/release-source/target/payments-browser/demo-run-ba9f087c867041a88128a89eb328862a/royal.png) · [Paid PDF](../../../invitemagic/target/release-11a/release-source/target/payments-browser/demo-run-ba9f087c867041a88128a89eb328862a/royal.pdf) · [Paid MP4](../../../invitemagic/target/release-11a/release-source/target/payments-browser/demo-run-ba9f087c867041a88128a89eb328862a/royal.mp4) · [Checkout screenshots and simulated receipt](../../../invitemagic/target/release-11a/release-source/target/payments-browser/results) · [FFprobe and decode evidence](../../../invitemagic/target/release-11a/release-source/target/media-evidence.log) · [PDFBox evidence](../../../invitemagic/target/release-11a/release-source/target/pdf-evidence.log)

## Reproduce the verified runs

From the ignored candidate snapshot `target/release-11a/release-source`, with the repository's cached Maven dependencies, npm registry access and installed Chromium:

```powershell
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe).Source
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ../verify-maven.ps1 -Port 13361
.\mvnw.cmd -o -B -ntp -DskipTests package dependency:build-classpath '-Dmdep.outputFile=target/release-classpath.txt'
Push-Location frontend
npm.cmd ci --no-audit --no-fund
npm.cmd run lint
npm.cmd run test
npm.cmd run build
Pop-Location
Push-Location ../publish-check/frontend
npm.cmd ci --offline --no-audit --no-fund
npm.cmd run build:backend
Pop-Location
powershell.exe -NoProfile -ExecutionPolicy Bypass -File target/legacy-browser/verify.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File target/payments-browser/verify.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File target/payments-browser/verify-policy.ps1
$samples = (New-Item -Force -ItemType Directory target/premium-samples).FullName
.\mvnw.cmd -o -B -ntp '-Dtest=PremiumCollectionTests#encodesAndFullyDecodesSelectedCollectionSamples' "-Dpremium.samples=$samples" '-Dvideo.requireEncoder=true' verify
```

From `target/release-11a/supplemental-source`, run `powershell.exe -NoProfile -ExecutionPolicy Bypass -File ../verify-maven.ps1 -Port 13364 -Suite 'V009ReleaseUpgradeTests,BillingIntegrationTests#capturedOrderSurvivesAnInterruptedGeneration'` with the same encoder variables.

[Full Maven log](../../../invitemagic/target/release-11a/release-source/target/task11a-backend.log) · [Focused upgrade and recovery log](../../../invitemagic/target/release-11a/supplemental-source/target/task11a-backend.log) · [JAR and migration hash evidence](../../../invitemagic/target/release-11a/release-source/target/jar-evidence.log) · [Verified browser-tested JAR](../../../invitemagic/target/release-11a/verified-package/invitemagic-0.0.1-SNAPSHOT.jar)

## Rollback and remaining release gates

- To set the integration aside, retain the original checkout and save the release worktree or its approved patch plus this report. After copying evidence, the owner can remove the candidate using `git worktree remove D:\Projects\invitemagic-release-11a` once its uncommitted files are backed up and the worktree is clean. The original staged patch remains intact. Avoid a forced worktree removal on the uncommitted candidate.
- A deployment rollback requires a V010-aware binary and coordinated database plus private-volume backups. If a previous binary ignores billing flags or grants, keep paid writes unavailable during recovery. Preserve provider order mappings, paid ledger entries, publication revisions and immutable assets. V010 was tested as a forward migration.
- This work verified a fake merchant gateway. Real Razorpay Standard Checkout, signed webhook delivery through the production HTTPS ingress and operator workflows for refunds, disputes and reconciliation require separate acceptance. Keep live payments disabled.
- Docker and production ingress verification remain unavailable locally. Trusted forwarded-header and rate-limit handling, upload limits, outer-proxy CSP, security advisories, capacity and deployment rollback must be reviewed in the release environment.
- The existing restore suite passed. A coordinated production-style restore of ledger, draft, portrait, rendering and publication metadata with its private files remains unverified. Windows symlink checks still need a symlink-capable runner.

Verification is complete for Task 11A. All disposable fixture services used for this work were stopped. There was no commit, push, merge or deployment, and this task did not advance to Task 11B.
