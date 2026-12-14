# Task 11D payment readiness review

**IM-R02 remains open at P1. Production activation is blocked.** The application supports disabled billing and Razorpay Test Mode. There is no live gateway. The [operations runbook](../INVITEMAGIC_PAYMENT_OPERATIONS_RUNBOOK.md) contains the staging configuration, evidence checklist, exception queue, approval rules and rollback procedure.

## Baseline and scope

Reviewed on 14 December 2026 in `D:\Projects\invitemagic`. The primary branch is `fix/coordinated-disaster-recovery` at `e1116d7bf7025a2d815a30c47741891afef8a437`. Its direct ancestry includes 11B `c6a5adc`, 11A `4189d0a` and the payment merge `b88c550`. The 15-file 11C commit supersedes the pre-commit state in the earlier reports. The preserved receipt and drill log cover restoration with both original roots offline, validation of ten migrations, retained private assets and idempotent payment replay. The owner committed 11C and requested this phase. The three existing worktrees remain in place.

Proposed branch after owner approval is `fix/payment-production-readiness` from the full revision above. The Task 11D brief, functional architecture document and historical 11C patch were already untracked. The changes are in the primary working directory for review, with the index untouched. No live credentials, dashboard updates, merchant calls, refunds or deployment were used.

Reviewed the [integration](11A_RELEASE_INTEGRATION_REPORT.md), [security](11B_SECURITY_HARDENING_REPORT.md), [restore](11C_DISASTER_RECOVERY_REPORT.md), [consolidation](GIT_BRANCH_CONSOLIDATION_REPORT.md), [backlog](09_REMEDIATION_BACKLOG.md), [functional architecture](../INVITEMAGIC_FUNCTIONAL_ARCHITECTURE_AND_DATA_FLOW.md) and [11D brief](../INVITEMAGIC_TASK_11D_PAYMENT_PRODUCTION_READINESS.md).

## Transaction and authorization model

```mermaid
sequenceDiagram
    participant UI as Studio and CheckoutPage
    participant API as BillingController and StudioCheckout
    participant DB as MySQL V010
    participant RP as Razorpay TEST
    participant Worker as BillingRecovery
    UI->>API: Reviewed draft, revision, fingerprint, plan version, request key
    API->>DB: Lock customer and owned draft, reserve order and key
    DB-->>API: Commit reservation
    API->>RP: Create once with UUID receipt, INR paise and partial payment off
    RP-->>API: Order and receipt
    API->>DB: Lock order and bind validated reference
    API-->>UI: Public key and order terms
    UI->>RP: Open Standard Checkout
    par Signed callback
        UI->>API: Internal order ID, payment ID and signature
        API->>RP: Fetch payment after stored-order HMAC check
        API->>DB: Lock project and order, record attempt and settle once
    and Independent notification
        RP->>API: Raw JSON, event ID and signature
        API->>DB: Commit supported event and digest
        API-->>RP: HTTP 204
        Worker->>DB: Claim due inbox record
        Worker->>RP: Fetch current payment
        Worker->>DB: Apply through the same transaction and mark outcome
    end
    UI->>API: Finalize using a separate submission key
    API->>DB: Require purchased features and resume existing generation
```

The browser loads the provider script on demand. It uses a stable reservation key for retries, polls open orders every five seconds, and exposes order history at `/orders`. Closing the widget leaves an order available to resume. The client submits neither an amount nor a callback order identity to verification. An owned order is the authority for the expected provider order. A signed response still needs matching current payment evidence. The history API returns pages of 20 and details include at most 100 attempts. Financial close requires the ledger and provider reports.

| HTTP route under `/api/v1` | Contract |
| --- | --- |
| GET /packages | Localized catalog and availability. Bespoke is manual. |
| POST /orders | Authenticated, UUID Idempotency-Key and exactly draft, revision, fingerprint, packageCode and packageVersion. |
| GET /orders and GET /orders/{id} | Owned history and receipt with attempts. |
| GET /studio/drafts/{id}/order and /entitlements | Owner-scoped current order and effective capabilities. |
| POST /orders/{id}/verify | Owned order, paymentId and signature only. Invalid signature returns 400. Mismatch returns 409. Lookup failure preserves a recoverable state. |
| POST /webhooks/razorpay | Public signature-authenticated ingress. The controller reads up to 64 KiB, validates the raw HMAC before decoding and checks the event ID. Unsubscribed signed types are ignored. |

A customer-scoped key maps to one order and request fingerprint. One order per draft and one provider order per namespace are enforced in SQL. The server snapshots amount as a long in paise, currency INR, version, capability mask and hosting duration. Provider network I/O occurs outside the reservation transaction. Evidence processing locks the owned draft then the order, verifies amount, currency, provider reference and refund bounds, and checks payment ID uniqueness within the provider. Attempt state, settled reference and grants commit together. Grants are keyed by order and capability. The inbox records digest and identifiers, with a separate completion write. A crash between settlement and inbox completion can replay safely.

## State transitions and recovery

```mermaid
stateDiagram-v2
    [*] --> CREATED: reservation committed
    CREATED --> CHECKOUT_READY: provider binding
    CREATED --> REVIEW_REQUIRED: ambiguous or mismatched create
    REVIEW_REQUIRED --> CHECKOUT_READY: one valid missing binding recovered
    CHECKOUT_READY --> PENDING: authorization or unavailable lookup
    CHECKOUT_READY --> PAID: verified capture
    PENDING --> PAID: verified capture
    CHECKOUT_READY --> REVIEW_REQUIRED: mismatch or exhausted checks
    PENDING --> REVIEW_REQUIRED: mismatch or exhausted checks
    REVIEW_REQUIRED --> PAID: later valid capture on bound order
    PAID --> PAID: replay or review flag
```

A failed payment is an attempt state. It grants nothing. A delayed failure cannot downgrade a prior capture. A different capture after settlement raises a duplicate flag. Refund observations store cumulative amounts. A fully refunded payment first seen before settlement grants nothing. Previously paid orders retain their grants under existing policy. Review flags can coexist with PAID. The application flag represents the current reason, so finance must preserve an external incident timeline.

```mermaid
flowchart TD
    A[15 second fixed delay] --> B[Claim up to five due inbox records]
    B --> C[Fetch authoritative payment and resolve provider order]
    C --> D{Evidence and binding}
    D -->|Valid| E[Apply once and mark DONE]
    D -->|Contradiction| F[REVIEW]
    D -->|Unavailable| G[Retry or escalate]
    B --> H[Then claim up to five due orders]
    H --> I{Provider order bound}
    I -->|No| J[Search by receipt and validate exact match]
    I -->|Yes| K[List payments and apply each]
    J --> L[Bind one match or escalate ambiguity]
    K --> G
    G --> M[Persist due time or stop at 16 claims]
```

The single scheduler uses conditional counters and 90-second inbox and 120-second order leases. The retry backoff begins at 60 seconds and caps at one hour. A provider order binding resets the order polling counter. When the gateway is absent, scheduled billing processing returns immediately. Checkout pause keeps verification and reconciliation active when TEST remains configured. A delayed event against an exhausted order still needs valid evidence.

| Project | Effective rights |
| --- | --- |
| Grandfathered draft or invitation | Existing persisted free scope stays accessible. |
| New direct invitation under required billing | Standard card only. Direct premium creation is rejected. |
| Essential | CARD. |
| Premium | CARD, VIDEO and PREMIUM_TEMPLATE. |
| Royal | Premium plus PERSONALIZATION, WEBSITE and RSVP. Only WEBSITE and RSVP expire, relative to settlement using UTC. |

Studio checks the reviewed revision and recalculates its fingerprint and required capabilities. Premium and Royal purchase require renderer availability. Access follows the persisted project, paid state and unexpired capability. A separate deterministic Studio generation key protects card retry. Media failure leaves the settled purchase in place.

## Provider contract review

Official documentation checked on 14 December 2026. These are contract checks from source. They provide no merchant transaction evidence.

- The 36-character receipt fits the 40-character limit. Requests use integer minor units and disable partial payment. Receipt search can return containing matches, so the exact receipt, amount and INR checks at binding are important. Ambiguous creates stay under review. [Create order](https://razorpay.com/docs/api/orders/create/) · [Order search](https://razorpay.com/docs/api/orders/fetch-all/)
- The expected signature is HMAC-SHA256 over the server-stored provider order ID, a pipe separator and the payment ID. The adapter fetches payment evidence and verifies capture. The merchant's capture configuration remains unknown. [Standard Checkout](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/) · [Fetch payment](https://razorpay.com/docs/api/payments/fetch-with-id/) · [Order payments](https://razorpay.com/docs/api/orders/fetch-payments/) · [Capture settings](https://razorpay.com/docs/payments/payments/capture-settings/)
- Supported events are payment.authorized, payment.captured, payment.failed, order.paid and refund.processed. Order and payment events may describe the same capture. Current and previous webhook keys verify original bytes, and a reused event ID with changed signed bytes returns 409. Delivery order is unreliable. [Webhook verification](https://razorpay.com/docs/webhooks/validate-test/) · [Delivery behavior](https://razorpay.com/docs/webhooks/best-practices/) · [Orders](https://razorpay.com/docs/webhooks/orders/) · [Refunds](https://razorpay.com/docs/webhooks/refunds/)
- Server HTTP calls use a fixed HTTPS API host, Basic authentication, no redirects, four-second connect and nine-second request deadlines and a 512 KiB response limit. Webhook intake defers payment lookup to the worker. Production must demonstrate actual acknowledgment within the provider deadline and rejection of modified requests at the HTTPS ingress.

## Findings and changes

| Finding | Evidence and disposition |
| --- | --- |
| 11D-00 · P1 delayed webhook-only checkout | A new signed synthetic webhook through Nginx returned 204 but the order remained CHECKOUT_READY after 40 seconds without the callback. The disposable MySQL session was UTC+330 minutes. Inspection saw NEW, zero claims and 327 minutes remaining. V010 defaults use session-local CURRENT_TIMESTAMP for DATETIME while the scheduler compares UTC. BillingRecovery now inserts both inbox timestamps explicitly in UTC. BillingService also writes UTC order, attempt and refund observation timestamps and avoids moving the attempt time on an unchanged replay. Existing historical rows require reconciliation before cutover. [Initial failure](../../target/release-11d/source/target/edge-browser/before-utc-playwright.log) |
| 11D-01 · recovery after final lease | Both workers previously incremented the claim counter before I/O and checked exhaustion only after a normal return. A crash on claim 16 could lead to claim 17. BillingRecovery now routes expired final claims to review with a guarded update before another provider call. The regression seeds due rows at 16 and ticks twice, checking unchanged counts and null schedules. |
| 11D-02 · secret separation | BillingSettings checked the API key secret against only the current endpoint secret. It now rejects reuse as the rotation fallback as well. Tests exercise both invalid settings and legitimate old-key validation. |
| 11D-03 · unresolved provider state | PENDING can expose the original checkout action. Reusing an order protects its identity, while an unresolved authorization still needs provider investigation. Confirm the merchant retry policy before launch. Operational procedure directs support to reconcile first. |
| 11D-04 · manual financial review | The inbox and order review reason support triage. No dedicated dispute intake, historical review journal, settlement import or approved manual correction command exists. A refund without an order mapping may require external investigation. Finance approval and operator rehearsal remain open. |
| 11D-05 · capacity and compatibility | The worker processes bounded batches sequentially. Large provider responses, sustained outages and provider traffic behind a shared IP can delay processing. Measure backlog age, 429s and webhook latency under representative load. Check the real widget under the deployed CSP and the public HTTPS certificate. |

Changed application files are `src/main/java/com/invitemagic/billing/BillingRecovery.java`, `BillingService.java` and `BillingSettings.java`. Regression files are `src/test/java/com/invitemagic/billing/BillingIntegrationTests.java`, `PaymentSettingsTests.java`, `frontend/e2e/billing-payments.spec.ts`, `scripts/recovery/fixture/ReconcileRestoredPayment.java` and `scripts/recovery/fixture/verify-restored.mjs`. Documentation changes comprise this report, the payment operations runbook and the original remediation backlog with an appended status. Historical migrations and application pricing defaults are intact.

## Merchant evidence and release gates

| Gate | Decision | Evidence required or observed |
| --- | --- | --- |
| Local regression | **PASS with documented skips** | 198 Maven passes, 49 Vitest passes, 22 Playwright executions passed across three configurations, five recovery unit passes and a successful independent restore. |
| Actual Razorpay Test capture | **BLOCKED** | No owner-authorized Test credentials, approved offer amount or capture setting were available. Zero merchant transactions were initiated. |
| Signed HTTPS webhook | **BLOCKED** | No approved public staging URL or merchant webhook secret was available. TLS, public reachability, provider retries and actual widget CSP remain unverified. |
| Local webhook and checkout | **PASS** | Two independent synthetic purchases through the Windows Nginx fixture. One settled from a signed event without a callback. The other used browser checkout with dismissal, reload, callback and generation. |
| Restart and local reconciliation | **PASS** | The actual Spring scheduler processed a restored pending order using an in-memory fake capture, with checkout paused. A forced replay retained one settlement and the expected grants. |
| Provider reconciliation | **BLOCKED** | Merchant order and payment lookups, actual API errors, provider downtime and post-outage settlement comparison require a Test account. Local fault injection is recorded separately. |
| Financial operations | **BLOCKED** | Runbook and four read-only queries were exercised against the fake test namespace. Finance sign-off, bank settlement comparison, customer support exercise and exception ownership remain open. |
| Merchant refund or dispute | **NOT RUN** | No authorization for provider refunds. Only in-memory refund evidence and database observations were used. |
| Live-mode architecture | **PASS for design only** | The runbook specifies fail-closed startup, distinct environments and two independent approval decisions. Implementation and activation are outside this phase. |
| Production activation | **BLOCKED** | Merchant and operational acceptance, business policy, deployed HTTPS, Linux and container tests, native symlink tests, dependency scans, encrypted off-site recovery and capacity validation remain outstanding. |

The owner must configure the test pair and independent webhook secret through approved staging injection and authorize the hostname, amount and dashboard setup. The [merchant checklist](../INVITEMAGIC_PAYMENT_OPERATIONS_RUNBOOK.md#merchant-evidence-checklist) defines the proof to retain. There are no provider references, screenshots or merchant receipts to attribute to this run.

## Local verification

The isolated source copy under `D:\Projects\invitemagic\target\release-11d\source` excluded ignored local overrides, private files and databases. This directory is disposable and has no independent Git ref. The release artifact under test was built from 11C plus the listed working-tree changes. Its SHA-256 is `9397e1441b16ed81c83afb170bd69086439348d15440bf842f73ca4a3984226a`. The rehearsal records the parent Git revision and this independent artifact digest. All paths below refer to local evidence outside Git.

- **Maven and migration.** The final offline verification completed in 10 min 20 sec with 201 reported, 198 passed, zero failures or errors and three skips. The optional premium benchmark and two Windows-native symlink cases were skipped. Thirteen Flyway migration cases and the Spring startup case passed. The logged intentional failed migration belongs to the negative migration fixture. Fresh V001–V010 validation and repeat migration succeeded on disposable MySQL. The native English and Hindi samples each had 687 frames and 22.9 seconds of video. [Maven](../../target/release-11d/source/target/task11d.log) · [Fresh installation](../../target/release-11d/source/target/task11d-bootstrap.log)
- **Playwright.** Four Vite tests, eleven Spring tests and seven Windows Nginx tests passed. The Spring profile skipped six ingress or fake-provider cases, all executed successfully in the Nginx profile. The security-header case ran in both profiles. The two-hop ingress used loopback HTTP. [Vite](../../target/release-11d/source/target/legacy-browser/playwright-vite-latest.log) · [Spring](../../target/release-11d/source/target/legacy-browser/playwright-spring-latest.log) · [Nginx](../../target/release-11d/source/target/edge-browser/playwright.log)
- **Billing and access.** Seven MySQL integration tests and two configuration/signature tests passed. The billing test pool used UTC+05:30. Coverage includes forged amount, invalid HMAC, altered body, old and current webhook secrets, live-mode rejection, tenant boundaries, concurrent reservation, concurrent callback and inbox processing, out-of-order evidence, mismatched payment, currency and value, duplicate capture, synthetic partial and full refunds, failed attempts, authorized-only evidence and lost-create recovery. Bounded final claims were simulated at the persisted lease boundary. Network loss was simulated with an unavailable gateway. An actual merchant timeout remains untested.
- **Fulfillment.** A paid Essential order received an injected renderer I/O failure and HTTP 503. The same submission key recovered one invitation with no additional provider create. Premium and Royal grant tests simulated cinema availability, checked independent projects and moved only the two Royal hosting expiries into the past after checking their original 90-day window. The combined Royal media drill separately exercises a real encoder and generation replay. It covers queued and interrupted work independently from the injected card failure.
- **Ingress and accounting.** The first webhook-only test failed before the UTC fix. The corrected run on the same +330-minute offset delivered two simultaneous identical raw bodies, both 204. A modified body with the original signature returned 400 and a different valid digest under the same event ID returned 409. The final row was DONE with one claim and no pending deadline. The disposable read-only check counted two paid orders, two captured attempts, two CARD grants and one processed inbox row across the two checkout scenarios. No human settlement action occurred. [Before](../../target/release-11d/source/target/edge-browser/demo-run-c08d8f3bb9d44630955f7c1c83db7404/delivery-timing.log) · [After](../../target/release-11d/source/target/edge-browser/demo-run-2328b452ae3e48fb954138a18b73fa25/delivery-timing.log) · [Ledger check](../../target/release-11d/source/target/finance-check.log)
- **Frontend.** Offline locked installation added 232 packages. ESLint, 49 Vitest tests across nine files, TypeScript and Vite production build passed. Runtime wedding-font URLs and a 530.75 kB JavaScript chunk generated build warnings. The three fresh frontend entry files matched the Spring resources after line-ending normalization. All three packaged resources and ten migration SQL files matched their source bytes. [Unit results](../../target/release-11d/source/target/test.log) · [Build](../../target/release-11d/source/target/final-build.log) · [Parity](../../target/release-11d/source/target/parity.log)
- **Restart and pause.** The fixture restored a 79,362,881-byte checkpoint into an independent MySQL instance with the original database and storage offline. All ten migrations validated. New checkout returned 503, unpaid finalization returned 402 and the fresh draft had no order. The paid project retained its media, original invitation and job IDs, guest link, active publication and RSVP. The earlier revoked revision stayed inaccessible. The restarted scheduler settled a previously pending order using synthetic evidence before the explicit replay. The test observed a single attempt, expected grant count and zero provider creates. [Application drill](../../target/release-11d/source/target/restore-drill/final-rehearse.log) · [Scheduled reconciliation](../../target/release-11d/source/target/restore-drill/recovery-7be2ea53d1924545b4f20bb11fec01b9/payment-reconciliation.log)
- **Public expiry.** A supplemental disposable restore on loopback port 13387 used the same checkpoint. Verified 200 responses for website and guest access before expiry. Moved only the synthetic Royal RSVP grant expiry into the past and observed guest 404 with website 200. Then expired the WEBSITE grant and observed 404 for both the public site and revision-specific PNG. This was a manual local fixture check. No source or customer grant was edited.
- **Media and recovery.** The recovered PNG, PDF and MP4 matched the synthetic originals byte for byte. PDFBox rasterized the page. FFmpeg decoded the PNG and all MP4 streams. FFprobe reported 1080 × 1920 H.264 over 18.5 seconds. Two unfinished jobs completed once and replay used their original IDs. Five recovery unit checks passed and one native Windows symlink case skipped. [PNG](../../target/release-11d/source/target/restore-drill/recovery-7be2ea53d1924545b4f20bb11fec01b9/royal.png) · [PDF](../../target/release-11d/source/target/restore-drill/recovery-7be2ea53d1924545b4f20bb11fec01b9/royal.pdf) · [MP4](../../target/release-11d/source/target/restore-drill/recovery-7be2ea53d1924545b4f20bb11fec01b9/royal.mp4) · [Recovery tests](../../target/release-11d/source/target/recovery-tests.log)

The checkout captures below use Playwright's replacement widget and the isolated fake gateway. [Desktop](../../target/release-11d/source/target/edge-browser/results/billing-payments-fake-test-3fb5a-and-generates-one-paid-card/payment-desktop.png) · [Mobile](../../target/release-11d/source/target/edge-browser/results/billing-payments-fake-test-3fb5a-and-generates-one-paid-card/payment-mobile.png) · [Synthetic receipt](../../target/release-11d/source/target/edge-browser/results/billing-payments-fake-test-3fb5a-and-generates-one-paid-card/payment-receipt.png)

### Reproduction

Use a fresh source copy with the same changes, Java 25, Node 24, MySQL 8.4, FFmpeg and FFprobe 9.1, Chromium and Windows Nginx 1.30.9. Only the local evidence directory has the reused 11C verification wrappers. They create new isolated instances and private roots. The Maven wrapper launches `verify` with `-Dvideo.requireEncoder=true` and a generated loopback database. Keep the HTTP fixture scripts confined to synthetic data. Run from the isolated source root. Check each exit code and stop on failure.

```powershell
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG=(Get-Command ffmpeg.exe).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE=(Get-Command ffprobe.exe).Source
powershell.exe -NoProfile -ExecutionPolicy Bypass -File verify-maven.ps1 -Port 13381
.\mvnw.cmd -o -B -ntp -DskipTests package dependency:build-classpath '-Dmdep.outputFile=target/release-classpath.txt'
Push-Location frontend
npm.cmd ci --offline --no-audit --no-fund
npm.cmd run lint
npm.cmd test
npm.cmd run build
Pop-Location
powershell.exe -NoProfile -ExecutionPolicy Bypass -File target/legacy-browser/verify.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File target/edge-browser/verify.ps1
node.exe --test scripts/recovery/recovery.test.mjs
New-Item -ItemType Directory -Force target/restore-drill | Out-Null
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/recovery/fixture/seed.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/recovery/fixture/rehearse.ps1 -Revision e1116d7bf7025a2d815a30c47741891afef8a437
```

## Release and rollback

Before any merchant exercise, confirm time-zone provenance of existing rows, approve pricing and package snapshots, validate the real widget and signed HTTPS ingress, and assign finance and incident owners. Require a separate commercial decision for cancellation and refund eligibility, post-refund entitlement retention, disputes, tax invoices, retention policy and merchant activation. The proposed operating procedure preserves paid access while checkout is paused.

If the candidate must be withdrawn, stop new checkout, retain signed intake and verification where safe, reconcile unsettled orders, and select a billing-aware release compatible with V010 and the security baseline. Reverting the UTC fix can restore delayed inbox behavior, so verify the session time zone and inspect all due rows before resuming. Retain immutable media and all ledger entries. Use the [payment incident procedure](../INVITEMAGIC_PAYMENT_OPERATIONS_RUNBOOK.md#pause-recover-and-roll-back) and [coordinated restore procedure](../INVITEMAGIC_BACKUP_RESTORE_RUNBOOK.md) for recovery. No historical migration rollback is required.
