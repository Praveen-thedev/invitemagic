# InviteMagic Task 9A and 9B

The payment implementation is on the working tree of `feat/payments-monetization`. It adds paid Studio projects, a one-time Razorpay Test Mode checkout, a durable financial ledger and a server-side entitlement boundary. Billing defaults to disabled. Checkout, callback verification, asynchronous webhook fulfillment and paid card generation were exercised with a synthetic provider and disposable MySQL. Real Razorpay acceptance remains pending merchant Test Mode credentials and an approved HTTPS webhook endpoint.

## Audit and release inputs

- The branch started at the Task 7 merge. The Task 9 specification and Task 8/corrected catalog prerequisites were available on local `main`. I restored that prerequisite tree into the clean worktree while keeping the requested branch checked out and its history unchanged. The worktree therefore includes the prerequisite changes as well as Task 9. Review the payment delta against local `main`. [Task 9 specification](INVITEMAGIC_TASK_9_PAYMENTS_MONETIZATION.md) · [Task 8 report](INVITEMAGIC_TASK_8_ADVANCED_PERSONALIZATION_REPORT.md)
- The prerequisite tree had no billing, purchases or grant ledger. Owners are authenticated customers. Studio drafts have UUIDs, owner IDs, revisions and a private review fingerprint. Accepted finalization already reserves a stable generation key, creates an invitation, attaches it to the draft and queues video separately. Billing reuses that workflow. Public microsites continue to serve publication-scoped artwork and media.
- The next managed Flyway version is V010. The existing local database was previously found untracked with V009-shaped tables and a missing V008 microsite constraint. This run made no changes to it or to production. Apply V010 only on a fresh, appropriately tracked or properly adopted target after schema review. [Flyway adoption report](INVITEMAGIC_FLYWAY_ADOPTION_FIX_REPORT.md)

## Commercial model and rights

| Package | Grants on a single reviewed Studio project |
|---|---|
| Essential | Standard card PNG/PDF. |
| Premium | Essential plus premium card designs and cinematic MP4. |
| Royal | Premium plus supported advanced personalization, RSVP and one wedding website with configurable hosting days starting on verified payment. |

Amounts are operator-configured integer paise in INR. The package version, exact total, benefits and hosting days are snapshotted at reservation. Raise the package version whenever configured benefits or prices change. Existing orders retain their original quote. Bespoke remains a manual product outside automatic checkout. This implementation has no subscriptions, upgrades or automatic fees. Test prices used by fixtures are synthetic and require no commercial decision.

Draft editing, browsing and private preview remain available under existing validation, preview limits and photo controls. New drafts created in Test Mode become managed projects. New standalone card creation directs customers to Studio through HTTP 402 when billing mode is active. Existing standalone creation operations can recover with their original matching keys. Previously existing invitations and unmarked drafts retain their access. The grant check in Studio's locked accept operation precedes creating any new invitation. Accessible capabilities on managed invitations are checked on card edits/downloads, video queue admission/downloads, RSVP activation, and website publication and public hosting. Grant expiry does not remove files. Already accepted Studio generation can resume with its existing generation key following a render failure.

## Data and processing model

| V010 table | Purpose and protection |
|---|---|
| `billing_projects` | Links a Studio UUID and owner to the managed cohort. |
| `billing_orders` | One order per project. Holds owner, immutable offer snapshot, provider/mode, provider order, payment state, accepted capture, timestamps and bounded recovery state. |
| `billing_requests` | Owner-scoped request key and purchase fingerprint. Replays return the same order even after checkout pauses or configured offers change. |
| `billing_payments` | Records individual authoritative payment attempts, uniquely keyed by provider, mode and payment reference. |
| `billing_grants` | Unique order/capability pairs. Website rights are time-limited; granted card, MP4 and RSVP rights have no automatic expiry in this release. |
| `billing_webhooks` | Minimum information for durable processing. Provider/mode/event IDs and signed body digests deduplicate retries. Due rows are indexed. |
| `billing_refund_observations` | Append-only cumulative refund amounts observed from the provider. Customer access and financial records are preserved pending a reviewed refund policy. |

Reservation locks the project and checks the owner, revision and requested package against the private review. The provider create call runs after the database reservation has committed. The local UUID is the provider receipt. An uncertain network result is recovered by exact receipt lookup and a fresh provider order read. An empty search never authorizes creating another provider order. Fulfillment locks the local order and records the accepted payment and all grants in one transaction. Database uniqueness plus row locking handles overlapping callbacks, scheduled reconciliation and signed events.

```mermaid
stateDiagram-v2
    [*] --> CREATING
    CREATING --> CHECKOUT_READY: provider order linked
    CREATING --> REVIEW_REQUIRED: ambiguous create
    REVIEW_REQUIRED --> CHECKOUT_READY: exact receipt recovered
    CHECKOUT_READY --> PENDING: authorization or provider verification delayed
    CHECKOUT_READY --> PAID: exact captured payment and paid order
    PENDING --> PAID: exact captured payment and paid order
    REVIEW_REQUIRED --> PAID: late verified capture
    PENDING --> REVIEW_REQUIRED: bounded retries exhausted
    CHECKOUT_READY --> REVIEW_REQUIRED: mismatch or unresolved order
    PAID --> PAID: duplicate delivery or refund recorded separately
```

Closing the checkout modal changes the UI notice. The provider order remains usable while open for checkout. An authorized payment remains pending. A captured payment wins over stale failed observations. A second capture is recorded and flags review rather than issuing more grants. A webhook can still reconcile a late verified capture when scheduled order checks have stopped. The inbox and order reconciler use a bounded retry schedule and durable due dates. Billing timestamps used for leases and expiry are stored and compared in UTC, including when MySQL's session timezone differs.

## HTTP and UI contracts

| Entry point | Contract |
|---|---|
| `GET /api/v1/packages` | Public package version, amount in paise, currency, features, localized names and descriptions, hosting limits, checkout and renderer availability. No commercial package data when checkout is paused. |
| `POST /api/v1/orders` | Authenticated. UUID `Idempotency-Key`. JSON fields `project`, `revision`, `packageCode`, `version`. The server supplies the owner, amount, currency and grants. Unknown purchase fields are rejected. |
| `GET /api/v1/orders?page=0` and `GET /api/v1/orders/{id}` | Owner-scoped history and order detail with a support reference, fulfillment state and, when eligible, Razorpay test public key plus provider order. |
| `POST /api/v1/orders/{id}/verify` | Authenticated owner. Accepts `razorpay_order_id`, `razorpay_payment_id`, `razorpay_signature`. Returns current order state. |
| `POST /api/v1/webhooks/razorpay` | Exact JSON request bytes, 64 KiB limit, signed with `X-Razorpay-Signature` and identified with `X-Razorpay-Event-Id`. Supported valid events are acknowledged with 204 after durable insert. |
| `GET /api/v1/studio/drafts/{id}/entitlements` | Owner-scoped project eligibility and effective capabilities. Includes an existing order when present. |

Example order input for a reviewed synthetic draft. The response total comes from configuration.

```json
{
  "project": "11111111-2222-4333-8444-555555555555",
  "revision": 1,
  "packageCode": "ESSENTIAL",
  "version": 1
}
```

In Studio, prepare the private preview on **Review**. Eligible package choices and exact INR totals appear below the preview. Confirm the test order and open hosted checkout on its status page. **Orders** shows history, current status and a link back to Studio after verified payment. Order details read failed fulfillment from the existing generation or video job records. A render failure leaves payment verified and routes the owner back to Studio to recover the existing operation.

### Synthetic payment evidence

| Receipt field | Example |
|---|---|
| Environment | Disposable synthetic provider, no Razorpay merchant transaction |
| Support reference | Local order UUID shown in the screenshot |
| Package and total | Essential v1, INR 299.00 in the fixture |
| Timeline | Checkout dismissed, reopened, authorized-only pending, signed capture received, paid, PNG/PDF generation accepted |
| Document type | Test payment acknowledgement |

[English desktop package selection](samples/payments/synthetic-pricing-en.png) · [Hindi mobile package selection](samples/payments/synthetic-pricing-hi.png) · [Synthetic paid status](samples/payments/synthetic-paid-order.png)

## Security review

- Checkout signature verification uses the stored provider order ID and payment ID, HMAC SHA-256, and a constant-time digest comparison. A valid signature alone grants nothing. The server fetches the provider payment and order independently and verifies association, immutable amount, currency, captured payment and paid order. Test key IDs must begin with `rzp_test_`. The HTTP adapter can contact only Razorpay's fixed HTTPS API host and limits request time and response size. [Razorpay Standard Checkout](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/) · [Razorpay order payment lookup](https://razorpay.com/docs/api/orders/fetch-payments/)
- Webhook signatures cover exact raw bytes before JSON interpretation. The independently configured webhook secret and optional previous webhook secret support rotation. Persisted fields are event identity, digest, type, order/payment references, retry state and timestamps. No raw webhook payloads, signatures, card data, UPI PINs, banking credentials or provider secrets are persisted. Workers fetch authoritative provider evidence. [Razorpay webhook verification](https://razorpay.com/docs/webhooks/validate-test/)
- Customer payment routes require the existing bearer token and ownership. The exact webhook POST route is publicly reachable for signature validation. The existing bearer-only, stateless CSRF design remains in place. Protected payment writes use the existing limiter pattern, the checkout script loads only in the payment component and the direct order page permits only the fixed provider endpoints in its checkout CSP additions.
- Capture, refund evidence, and access grants remain distinct. Support reviews late, mismatched, duplicate or refunded payments with the local reference. No manual operator endpoint, refund initiation, finance export or tax invoice delivery was added. Those belong to 9C.

## Configuration and rollback

Run locally as a regular user from `D:\Projects\invitemagic`. Provision the reviewed schema on an isolated Test Mode environment before enabling checkout. Keep Hibernate at `ddl-auto=validate` and Flyway under the existing separate deployment process.

```powershell
Set-Location D:\Projects\invitemagic
npm.cmd --prefix frontend run build:backend
.\mvnw.cmd -B -DskipTests package

# In a separate disposable test shell, inject test keys and the independent
# webhook secret from approved secret storage before starting the application.
$env:APP_BILLING_MODE = 'test'
$env:APP_BILLING_CHECKOUT_ENABLED = 'true'
$env:APP_BILLING_PACKAGE_VERSION = '1'
# Set APP_BILLING_ESSENTIAL_PAISE, APP_BILLING_PREMIUM_PAISE,
# APP_BILLING_ROYAL_PAISE and APP_BILLING_ROYAL_HOSTING_DAYS to approved test values.
# Use APP_BILLING_KEY_ID, APP_BILLING_KEY_SECRET and APP_BILLING_WEBHOOK_SECRET.
# Configure the verified disposable datasource and private asset roots as usual.
java -jar target/invitemagic-0.0.1-SNAPSHOT.jar
```

Configure the Test Mode webhook for `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid` and `refund.processed`. Ensure the merchant test account is configured for capture. Configure a gateway that forwards unmodified webhook request bytes and headers. Deploy neither live settings nor credentials.

For checkout rollback, set `APP_BILLING_CHECKOUT_ENABLED=false` with test mode and verification secrets preserved. This blocks new orders and opening checkout while allowing existing callbacks, webhooks and recovery. Keep V010 rows, invitation storage and generated media. Before any binary rollback, quiesce new writes, retain a matched database/object checkpoint, and preserve the version capable of processing open test orders. Investigate uncertain provider creates by merchant receipt and reconcile duplicates in the provider dashboard. An old binary predates project gating, so keep write traffic quiesced during that rollback. Restoring a checkpoint requires its own data reconciliation and authorization.

## Verification and acceptance boundary

- The synthetic checkout uses a fake adapter present only in test sources. The Playwright mock substitutes the fixed checkout script URL and never calls Razorpay. It exercises English desktop pricing, Hindi mobile pricing, dismissed and reopened checkout, pending authorization, a signed webhook, an owner-visible paid receipt, private PDF and submitted fulfillment. The first browser pass exposed inconsistent MySQL session time versus UTC for the inbox due date. Explicit UTC writes corrected the issue. [Synthetic browser log](../target/task9/billing-final-browser.log)
- Maven integration coverage uses guarded disposable MySQL and the real Spring security filter. It exercises purchase protection and owner isolation, malformed and forged inputs, authorization without capture, concurrent requests, callback and webhook races, repeated event IDs/body digests, uncertain create recovery by receipt, wrong amount/currency, duplicate captures, stale failures and cumulative partial/full refund observations. Existing migration tests cover a V009 baseline rehearsal followed by V010 as well as a fresh V001–V010 install.
- The frontend built using `build:backend`; ESLint passed and Vitest passed 49 tests.
- Full Maven `verify` passed with 185 passed, three skipped and zero failures on native disposable MySQL 8.4. The skipped cases were the two Windows symlink assumptions and the opt-in premium media benchmark. The final focused run, after adding explicit fulfillment failure reporting, passed all 17 billing and migration cases. It checked that an interrupted paid project reports failed fulfillment, resumes with the same invitation and grant, and that website expiry preserves the card download. [Full backend log](../target/task9-verified-backend.log) · [Final focused backend log](../target/task9-verified-focused.log)
- The billing-disabled browser regressions passed all ten packaged Spring Boot scenarios and all four Vite scenarios. The one synthetic billing scenario ran separately with billing enabled. [Packaged browser log](../target/task9/playwright-spring.log) · [Vite browser log](../target/task9/playwright-vite.log)

```powershell
# Guarded fake browser acceptance. Requires local MySQL 8.4, Java 25,
# Node/npm and the project's Playwright Chromium browser.
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\scripts\TestBillingBrowser.ps1
```

Remaining release gates are an approved Razorpay merchant Test Mode transaction and independent verified webhook delivery through the intended HTTPS origin, operator review of commercial limits, privacy/refund terms, any tax treatment, backup/restore and hosted CI or container smoke. Review Phase 9A/9B before Phase 9C. Live mode is rejected by configuration. Nothing was committed, pushed, deployed, or written to a customer or production database.
