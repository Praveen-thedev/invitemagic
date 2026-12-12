# InviteMagic Task 9A and 9B · Payments and monetization

## Baseline and product decisions

The branch `feat/payments-monetization` starts at merged Task 8 commit `583585e`. Task 7's publication snapshots and Task 8's private photo and immutable design references are the compatibility baseline. The repository had no orders, payment attempts or grants. The next migration in the Flyway classpath chain is V010. The similarly numbered historical manual scripts are outside the Flyway locations. [Task 7 report](INVITEMAGIC_TASK_7_WEDDING_MICROSITE_REPORT.md) · [Task 8 report](INVITEMAGIC_TASK_8_ADVANCED_PERSONALIZATION_REPORT.md)

Billing defaults to disabled. An opt-in switch marks **new** Studio drafts as purchase-scoped. Existing drafts, invitations, video downloads, approved microsites, and RSVP operations retain their existing access. New legacy form users can generate and download standard cards under the existing limits. When paid-project enforcement is on, premium designs and monetized capabilities on new projects are available through Studio. Catalog browsing, private previews and draft preparation remain available.

| Configured package | Grants for one Studio draft and its invitation | Expiration |
| --- | --- | --- |
| Essential | Card generation and PNG/PDF downloads | Existing asset retention policies |
| Premium | Essential plus cinematic video and premium designs | Existing asset and video retention policies |
| Royal | Premium plus supported personalization, wedding website and RSVP | Website and RSVP expire after the configured hosting duration from capture; card and video retain their existing policies |
| Bespoke | Manual quotation | Agreed outside checkout |

Monetization uses exact integer INR paise. Packages are configured with a code, version, price and hosting days. Order snapshots preserve the quoted total, benefits and term. Package pricing and version changes apply to new orders. Each draft has one order. Customers can reopen that order after closing the provider window, and multiple attempts can be recorded against it. Draft details are held while the payment is unresolved. After payment they can be edited within the purchased capabilities. Phase 9A/B leaves package upgrades, replacement checkout after exhausted review, operator refunds, disputes, tax invoices and finance exports for a later review.

## Architecture and states

Spring reserves the order in a short MySQL transaction. It then sends Razorpay a unique receipt based on the local UUID and the precise server total. A timeout or uncertain response enters review, and reconciliation searches by the same receipt. It never creates a second provider order automatically. Public checkout data contains the test key ID, provider order, quoted amount and currency. Razorpay Standard Checkout collects payment details. The React app only loads the official script on the checkout screen when the customer selects Pay. The checkout document on Spring and Nginx has a Razorpay-specific CSP. Existing strict guest and microsite policies still apply. [Razorpay Standard Checkout](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/) · [Razorpay receipt lookup](https://razorpay.com/docs/api/orders/fetch-all/)

```mermaid
stateDiagram-v2
    [*] --> CREATED: reserve a local order
    CREATED --> CHECKOUT_READY: verified provider order is bound
    CREATED --> REVIEW_REQUIRED: create response uncertain
    REVIEW_REQUIRED --> CHECKOUT_READY: reconciliation finds one matching receipt
    CHECKOUT_READY --> PENDING: authorization or verification is pending
    CHECKOUT_READY --> PAID: confirmed capture
    PENDING --> PAID: confirmed capture
    CHECKOUT_READY --> REVIEW_REQUIRED: conflicting evidence or checks exhausted
    PENDING --> REVIEW_REQUIRED: conflicting evidence or checks exhausted
    REVIEW_REQUIRED --> PAID: late confirmed capture
    PAID --> PAID: stale failure, additional capture or refund observation
```

The verification endpoint authenticates the customer first, computes the callback HMAC over the **stored** provider order ID and supplied payment ID, and compares the fixed-size digest in constant time. It then fetches the payment from the fixed Razorpay HTTPS host and checks identifier, order association, amount, currency, capture status and refund total. Authorized-only attempts remain pending. The webhook authenticates exact bounded bytes with a separate key before parsing. It supports the previous webhook key during rotation, durably records only event identifiers, a payload digest and payment/order identifiers, and acknowledges supported deliveries after commit. The worker independently fetches payment evidence. [Razorpay webhook validation](https://razorpay.com/docs/webhooks/validate-test/) · [Razorpay order payments](https://razorpay.com/docs/api/orders/fetch-payments/)

Grants and verified settlement are written together under row locks. Unique constraints fence reused request keys, provider IDs, event IDs and grants. Paid state survives stale failures. Additional captures raise review and produce no second grant. Reconciliation uses a separate scheduler, bounded batches, leases and retry delay. It records exhausted events for review. A refund observation preserves the order and attempts and raises review. A first observation of a fully refunded payment grants nothing. An existing settlement and its grants remain available pending the operator policy review. Existing Studio generation jobs handle fulfillment outside billing transactions. Studio resumes an existing paid generation using its normal retry path and reuses its generation identity.

## Database and integration changes

| Files | Change |
| --- | --- |
| `V010__project_payments.sql` | Adds persisted billing scope on drafts/invitations and six tables for orders, idempotency keys, attempts, refund observations, grants and the minimal webhook inbox |
| `billing/BillingSettings.java`, `BillingConfiguration.java`, `PaymentGateway.java`, `RazorpayGateway.java`, `PaymentSignatures.java` | Supported modes, package configuration, provider boundary and cryptographic validation |
| `billing/BillingController.java`, `BillingService.java`, `BillingRecovery.java`, `ProjectAccess.java` | Customer APIs, transactional ledger, reconciliation, authorization and grant enforcement |
| `StudioCheckout.java`, `StudioDraftStore.java`, `StudioFinalization.java` | Reviewed inputs, draft reservation and entitlement checks before generation |
| `InvitationGenerationService.java`, `GenerationRequest.java`, `GenerationTransactions.java`, `InvitationEditingService.java`, `StoredInvitationFiles.java` | Persistent invitation scope, paid idempotency, template and export enforcement |
| `VideoAdmission.java`, `MicrositeService.java`, `RsvpService.java` | Video admission and delivery, website publication and expiry, RSVP capability |
| `SecurityConfiguration.java`, `AuthRequestFilter.java`, `HomeController.java`, `frontend/nginx.conf`, `application.properties`, `.env.example` | Method-specific webhook ingress, owner routes, request budgets, checkout document policy and test-mode configuration |
| `frontend/src/features/billing/`, React routes, Studio review, English/Hindi messages, Spring-served assets | Package comparison, hosted checkout, durable status and history, route integration and localization |
| `BillingIntegrationTests.java`, `PaymentSettingsTests.java`, test-only gateway and fixture, `FlywayMigrationTests.java`, `billing-payments.spec.ts` | Database, signature, concurrency, browser and compatibility checks |

## API contracts

Amounts and currency are server-owned. The checkout creation and verification endpoints reject unknown fields. An opaque local UUID serves as the support reference. The authenticated invitation and order APIs continue to use explicit bearer authorization.

| Method and path | Request and response |
| --- | --- |
| `GET /api/v1/packages` | Localized names and descriptions, configured plan versions, INR paise, capabilities and hosting durations, manual quotation marker and checkout availability |
| `POST /api/v1/orders` | UUID `Idempotency-Key`; JSON `draft`, `packageCode`, `packageVersion`, `revision`, `fingerprint`. Returns owner receipt and checkout fields when ready. |
| `GET /api/v1/orders?page=0` | Paginated owner receipts |
| `GET /api/v1/orders/{id}` | Owner receipt, fulfillment result and provider attempt states |
| `POST /api/v1/orders/{id}/verify` | JSON `paymentId` and `signature`. Returns the current owner receipt. |
| `GET /api/v1/studio/drafts/{id}/entitlements` | Whether purchases are required and current effective grants |
| `GET /api/v1/studio/drafts/{id}/order` | Owner receipt wrapper, with a null order before reservation |
| `POST /api/v1/webhooks/razorpay` | Raw JSON capped at 64 KiB, `X-Razorpay-Event-Id` and `X-Razorpay-Signature`. Supported verified events return 204 after durable intake. |

Other owners receive 404 on scoped lookups. Insufficient grants return 402. Stale package/version, reused keys with different input and conflicting evidence return 409. Provider outages leave previously verified access available and allow pending work to reconcile. Browser refresh requires the existing sign-in flow, then restores the order from MySQL.

Example checkout request body, with an owner bearer token and a UUID `Idempotency-Key` header. Copy the revision and fingerprint from the current Studio private review.

```json
{
  "draft": "<draft UUID>",
  "packageCode": "ESSENTIAL",
  "packageVersion": 4,
  "revision": 2,
  "fingerprint": "<private review fingerprint>"
}
```

## Configuration and rollout

Apply V010 with the established Flyway migration identity before starting the new binary. The runtime database user needs the usual reads and writes on the six new tables. Preserve the V010 schema and billing rows when rolling back, and stop write traffic to paid project routes before running an older binary that predates the entitlement checks. For a normal checkout pause, set `APP_BILLING_CHECKOUT_ENABLED=false` and keep the test gateway configured so signed callbacks and reconciliation continue. Stored grant checks still apply when checkout is paused.

Use an external Spring config or a secret manager. Set `APP_BILLING_MODE=TEST` only with a Razorpay test key ID and separate test key and webhook secrets. A previous webhook secret can be configured temporarily for rotation. Inject credentials into the local process through the secret provider. Configure all offered numeric amounts in paise. This example assumes an external `application-billing-test.properties` supplied by the operator. Supply the chosen values wherever a placeholder appears.

```properties
app.billing.plans[0].code=ESSENTIAL
app.billing.plans[0].version=<approved positive integer>
app.billing.plans[0].amount=<configured integer paise>
app.billing.plans[0].hosting-days=0
# Add PREMIUM at index 1 and ROYAL at index 2. ROYAL needs 1–730 hosting days.
```

From a regular PowerShell session in `D:\Projects\invitemagic`, use a disposable MySQL database, storage root, and a Razorpay dashboard configured for test mode. Start with billing required only for the isolated fixture.

```powershell
Set-Location D:\Projects\invitemagic
$env:APP_BILLING_MODE = 'TEST'
$env:APP_BILLING_CHECKOUT_ENABLED = 'false'
$env:APP_BILLING_REQUIRED = 'false'
$env:SPRING_CONFIG_ADDITIONAL_LOCATION = ''
npm.cmd --prefix frontend run build:backend
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\scripts\dev\start-video.ps1
```

For a merchant-account verification, configure a reachable **HTTPS test webhook** for `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid`, and `refund.processed`. Enable the merchant test capture policy, use a synthetic wedding, and compare the local support reference to the provider order receipt. Check payment confirmation, the captured attempt, one grant per capability and a downloadable file. No test credentials or reachable merchant test webhook were configured in this session. The browser and ledger evidence in this report uses a labeled local fake adapter. Test-only classes are excluded from the production JAR.

## Operational review and remaining limitations

- If reconciliation reports an uncertain order, look up the local UUID as a receipt in the Razorpay test dashboard before taking action. Preserve both records and the order's review state. For duplicate capture or a refund observation, compare the captured and refunded totals and send the reference to authorized support. Webhook review rows and the oldest pending age provide the operator evidence. Phase 9C is the gate for manual refund and reconciliation actions.
- The Spring browser currently requires a fresh private preview after returning to Studio. A payment does not trigger rendering by itself. A customer can return to the same paid operation and resume it.
- Website hosting starts at capture. Expiration prevents public website/media access and new RSVP submissions. Existing downloads and RSVP history remain available under the applicable access rules.
- Release review still requires a merchant test checkout and signed webhook, capture policy, agreed pricing and terms, tax/refund/privacy sign-off, a billing-aware restore drill, hosted CI and Docker smoke. Live mode is blocked in configuration. Phase 9C awaits approval.

## Local test commands and evidence

The Windows test harnesses below are local files in the ignored `target/payments` folder. They use loopback MySQL instances with independent data directories and verify fixture identity before seeding. The payment browser fixture runs the real Spring code with a test-classpath gateway. The existing packaged regression suite uses the production build with billing disabled.

```powershell
Set-Location D:\Projects\invitemagic
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build:backend
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe).Source
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\payments\verify-backend.ps1
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\payments\verify-browser.ps1
.\mvnw.cmd -o -B -ntp -DskipTests package
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\payments-regression\verify-browser.ps1
```

On a fresh checkout with Docker, `bash scripts/ci/backend.sh` provisions the database for Maven verification and performs the container smoke checks. The test-only Spring main, `com.invitemagic.billing.BillingFixture`, requires a guarded loopback MySQL fixture. Its browser scenario is `frontend/e2e/billing-payments.spec.ts` in the existing production Playwright configuration, enabled with `E2E_BILLING_FAKE=true` and the disposable fixture's `E2E_BACKEND_URL`.

| Local check | Result |
| --- | --- |
| Full Maven verification | 186 passed, 3 skipped, zero failures. Used disposable MySQL 8.4 and required native FFmpeg/FFprobe. The two Windows symlink tests and opt-in premium media benchmark were skipped. [Full backend result](../target/task9-verify.log) |
| Payment, security and migration suite | 18 passed with MySQL 8.4. It covered mode guards, key rotation, ownership, invalid money inputs, wrong association and currency, duplicate reservation, callback/webhook contention, exact raw body validation, stale event ordering, duplicate capture, refunds, reconciliation and grant expiry. [Result](../target/task9-final.log) |
| React and Spring-served asset build | ESLint, 49 Vitest tests, TypeScript and Vite build passed. Vite reported runtime font URLs and a 530.57 kB JS bundle. [Lint](../target/payments/lint.log) · [Vitest](../target/payments/vitest.log) · [Build](../target/payments/frontend-build.log) |
| Existing browser regressions | Four Vite and ten Spring-served scenarios passed with billing disabled. They covered private artifact delivery, native media, Studio and personalization, publishing and revocation, RSVP, restart and prior-binary reads. [Vite](../target/payments-regression/playwright-vite.log) · [Packaged Chromium](../target/payments-regression/playwright-spring.log) · [Restart and compatibility](../target/payments-regression/run.log) |
| Local fake browser checkout | Passed on the rebuilt frontend and guarded Spring fixture. The official checkout JavaScript URL was intercepted by the browser test, and the capture came from the test-classpath gateway. [Chromium result](../target/payments/playwright.log) |
| Production packaging | The JAR contained the Razorpay adapter and V010. Inspection found the fake gateway and fixture only on the test classpath. [Package log](../target/payments/package.log) |

The final focused run includes the localized catalog response, mismatched order/currency cases and grant expiry checks added after the full regression run started. The final package and fake browser scenario use the updated implementation. Local Docker is unavailable and hosted CI was not run.

### Local checkout evidence

Chromium used a test-only gateway and a simulated provider window. It closed checkout, reopened the saved order after a login and reload, verified a synthetic captured payment, generated an invitation, downloaded its PDF and displayed its captured attempt in order history. The fixture recorded one paid order for 23,333 paise. This run exercised the application ledger and frontend, without a Razorpay sandbox transaction. Screenshots display fixture prices. [Playwright result](../target/payments/playwright.log) · [Synthetic receipt JSON](samples/payments-monetization/synthetic-payment-receipt.json)

**Desktop checkout, English**

![Desktop English package comparison](samples/payments-monetization/payment-desktop.png)

**Mobile checkout, Hindi**

![Mobile Hindi package comparison](samples/payments-monetization/payment-mobile.png)

**Synthetic payment confirmation**

![Application receipt after simulated capture](samples/payments-monetization/payment-receipt.png)

