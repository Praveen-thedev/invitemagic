# InviteMagic payment operations

## Operating boundary

Only the disabled and Razorpay TEST configurations exist. The merchant drill requires the account owner's authorization for the Test account, prices, HTTPS host and dashboard changes. Use synthetic identities, disposable MySQL, private test storage, a separate signing key and a dedicated staging hostname. Keep production networks, customer data and real payment instruments out of the exercise. A fake gateway is provided in test classes only.

## Configure the merchant rehearsal

1. The account owner selects **Test Mode** in the Razorpay Dashboard. Under **Account & Settings → Website and app settings → API Keys**, generate or select the dedicated test pair. Record the merchant account and key version in the restricted change ticket. Have the platform operator inject the secrets directly from the approved secret manager. Keep them out of chat, Git, scripts, browser bundles, command arguments and diagnostic dumps. [Razorpay API keys](https://razorpay.com/docs/payments/dashboard/account-settings/api-keys/)
2. Confirm the test capture setting with the merchant owner. The service expects provider capture and has no capture API call. Use an approved auto-capture configuration for this rehearsal. Track authorizations until capture or confirmed reversal. [Capture settings](https://razorpay.com/docs/payments/payments/capture-settings/)
3. Bind the settings below to a single isolated Spring deployment. Verify the service can read its own database and media paths, can resolve the provider and verifies its TLS certificate. Permit server egress to `https://api.razorpay.com`. Keep the application and management listeners private. Configure the canonical HTTPS origin and exact trusted ingress peers according to the [security report](audit/11B_SECURITY_HARDENING_REPORT.md).
4. Start with checkout paused. Use a protected external Spring properties file mounted read-only and set `SPRING_CONFIG_ADDITIONAL_LOCATION` to its absolute `file:` URL. The following example uses operator-supplied plan parameters. Provide all referenced values before startup. Repeat a complete block with contiguous indexes for additional offers. Use a new version whenever terms change.

```properties
app.billing.plans[0].code=ESSENTIAL
app.billing.plans[0].version=${ESSENTIAL_TEST_VERSION}
app.billing.plans[0].amount=${ESSENTIAL_TEST_PAISE}
app.billing.plans[0].hosting-days=0
app.billing.plans[1].code=PREMIUM
app.billing.plans[1].version=${PREMIUM_TEST_VERSION}
app.billing.plans[1].amount=${PREMIUM_TEST_PAISE}
app.billing.plans[1].hosting-days=0
app.billing.plans[2].code=ROYAL
app.billing.plans[2].version=${ROYAL_TEST_VERSION}
app.billing.plans[2].amount=${ROYAL_TEST_PAISE}
app.billing.plans[2].hosting-days=${ROYAL_TEST_HOSTING_DAYS}
```

| Actual setting | Test rehearsal value or source |
| --- | --- |
| `APP_BILLING_MODE` | `TEST` after the test account and host are approved. Default `DISABLED` removes gateway access. |
| `APP_BILLING_REQUIRED` | `true` before creating the purchase-scoped draft. Preserve this value throughout a pause. |
| `APP_BILLING_CHECKOUT_ENABLED` | Initially `false`. Use `true` only for the approved sandbox window and restart. |
| `APP_BILLING_KEY_ID` | Test public key matching `rzp_test_[A-Za-z0-9]{6,64}`. Confirm the Dashboard merchant separately. |
| `APP_BILLING_KEY_SECRET` | Secret manager reference to the matching API secret. |
| `APP_BILLING_WEBHOOK_SECRET` | Separate secret for this endpoint and environment. |
| `APP_BILLING_PREVIOUS_WEBHOOK_SECRET` | Empty except during monitored endpoint rotation. Never reuse the API secret here. |
| `INVITEMAGIC_PUBLIC_ORIGIN` | Approved staging HTTPS origin, without an API path. |

The three secret settings accept nonblank strings of length 16–256 when configured. Package codes must be unique, versions positive, and amounts whole INR paise from 100 through 100,000,000. These are application validation bounds. The merchant owner must verify provider limits and sign off each offer. Royal hosting is 1–730 days. Other packages require zero days. Bespoke is enquiry-only. Record the approved version, amount, currency, benefits, expiry, effective date and approver. Compare these with `GET /api/v1/packages` in both languages and the order snapshot. Stop if any differ.

## Configure and prove delivery

In Test Mode open **Accounts & Settings → Website and app settings → Webhooks → Add New Webhook**. Enter `https://<approved-staging-host>/api/v1/webhooks/razorpay`, the independent endpoint secret, and a monitored alert address. Select `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid` and, where approved, `refund.processed`. Confirm Test Mode before saving. The webhook is independent of the browser callback. [Dashboard setup](https://razorpay.com/docs/webhooks/setup-edit-payments/) · [Payments](https://razorpay.com/docs/webhooks/payments/) · [Orders](https://razorpay.com/docs/webhooks/orders/) · [Refunds](https://razorpay.com/docs/webhooks/refunds/)

- Confirm public DNS, certificate chain, hostname, POST reachability, no redirects or login challenges, JSON content type and an unmodified body up to 64 KiB. Preserve `X-Razorpay-Signature` and `X-Razorpay-Event-Id`. Redact headers, query strings, request bodies, guest tokens and provider payloads from logs and traces. Verify an unsigned synthetic POST is rejected and creates no inbox entry.
- Confirm the SPA opens Standard Checkout on direct and client-side navigation. Inspect CSP violations and verify the widget and frames load over HTTPS. Keep the approved policy enforced. Investigate any blocked resource by exact origin in staging. Never add blanket exemptions.
- Confirm a signed supported event returns 204 within five seconds, reaches the matching durable inbox row and reaches DONE after independent evidence retrieval. A 204 alone cannot prove settlement. Razorpay may retry non-2xx or timed-out deliveries for 24 hours and disable a failing endpoint. Check Dashboard delivery history during an incident. During rotation, retain the previous webhook secret for outstanding retries and approved replays, then remove it and verify rejection. [Signature and rotation](https://razorpay.com/docs/webhooks/validate-test/) · [Delivery, retries and ordering](https://razorpay.com/docs/webhooks/best-practices/)

## Merchant evidence checklist

1. Create one fresh synthetic customer and reviewed draft for each approved offer. Check the entitlement endpoint before purchase. Reserve a package, cancel the widget, reload and verify the same order and receipt. Compare exact INR paise in the package, internal order, provider order and widget.
2. Use only the official Test Mode simulation methods. Exercise failure and success on separate attempts. Check the signed callback against the stored provider order, then verify the authoritative payment ID, order, currency, amount, capture status and refunded total. Confirm one settled attempt and one row per purchased capability. [Checkout and test instruments](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/) · [Payment lookup](https://razorpay.com/docs/api/payments/fetch-with-id/)
3. For a second order, close the client after the provider response and prevent the browser callback from reaching staging. Verify the signed notification independently, record acceptance latency and the inbox outcome, then check the paid project after restart. For a third order, deliver both paths concurrently and replay the same delivery through an approved provider facility. Validate no second settlement. Run payload mutation and timeout cases on isolated fixtures.
4. Confirm direct standard-card access, denial of direct premium creation, cross-project denial, reviewed generation, PNG/PDF download, private video playback, publication, RSVP and post-expiry refusals. Reopen existing purchases with checkout paused. Verify generation retry with the same submission key and order.
5. Record release and JAR digest, UTC window, mode, package version, minor units, masked references, redacted event ID digest, delivery result, capture timestamp, settlement and grant counts, generated identifiers in the restricted ticket, operator and independent reviewer. Keep the full mapping in the controlled ledger. Exclude secrets, raw payloads, authentication headers, customer details and payment instruments from ordinary evidence.

## Daily reconciliation and escalation

Finance owns the daily UTC cutoff and independent sign-off. Operations reviews the queue each shift. Use a least-privilege read-only account on the selected environment and parameterized UTC timestamps. Compare overlapping windows and carry forward every unresolved prior exception. Include late payments on orders created before the window. A test capture confirms the application payment state. Merchant bank settlement requires a separate finance check.

```sql
SELECT o.state, o.review_reason, COUNT(*) AS orders,
       SUM(o.amount) AS order_value_paise
FROM billing_orders o
WHERE o.provider = 'RAZORPAY_TEST'
  AND (o.created_at >= :start_utc AND o.created_at < :end_utc
       OR o.paid_at >= :start_utc AND o.paid_at < :end_utc
       OR o.state <> 'PAID' OR o.review_reason IS NOT NULL)
GROUP BY o.state, o.review_reason;

SELECT o.id, o.state, o.review_reason, o.package_code, o.package_version,
       o.amount, o.currency, o.polls, o.next_check,
       (SELECT COUNT(*) FROM billing_attempts a WHERE a.order_id=o.id
         AND a.provider=o.provider AND a.payment_id=o.settled_payment) AS settled_matches,
       (SELECT COUNT(*) FROM billing_grants g WHERE g.order_id=o.id) AS grants_found,
       BIT_COUNT(o.benefits) AS expected_paid_grants
FROM billing_orders o
WHERE o.provider='RAZORPAY_TEST'
  AND (o.review_reason IS NOT NULL OR o.state <> 'PAID'
       OR o.paid_at >= :start_utc AND o.paid_at < :end_utc);

SELECT state, COUNT(*) AS events, MAX(tries) AS max_tries,
       MIN(created_at) AS oldest_utc
FROM billing_webhook_inbox
WHERE provider='RAZORPAY_TEST' AND state <> 'DONE'
GROUP BY state;

SELECT COUNT(*) AS deferred_first_deliveries, MAX(next_check) AS latest_due
FROM billing_webhook_inbox
WHERE provider='RAZORPAY_TEST' AND state='NEW' AND tries=0
  AND next_check > UTC_TIMESTAMP(6);
```

Before cutover check the historical session time zone for each deployment. Earlier billing writers mixed local DATETIME defaults with UTC deadlines. Investigate future first deliveries immediately and expand reconciliation windows across the time-zone offset and daylight-saving boundaries. Compare provider timestamps and delivery history independently. Preserve original records and let the scheduler process due rows. Escalate urgent exceptions for a separately authorized recovery procedure. Avoid bulk time shifts because other deadlines already used UTC. Verify the actual database clock and session time zone on each instance.

Keep query results restricted. Compare exact capabilities and expiry, even when counts agree. Match each provider capture in both directions by merchant, mode, provider order, internal UUID receipt and payment ID. Retrieve attempts including failures and authorizations, compare gross captured amount per currency, last cumulative refund per payment, net, fees, tax, transfers and settlement references against authorized reports. Order value includes unpaid orders. Never sum successive cumulative refund observations. Recheck changed attempts and refunds by `updated_at` and `observed_at`, including older paid orders. Escalate a missing binding, unmatched capture, duplicate capture, divergent amount, orphan grant or unapproved access immediately. [Order lookup](https://razorpay.com/docs/api/orders/fetch-all/) · [Order payments](https://razorpay.com/docs/api/orders/fetch-payments/)

| Observation | Operator action |
| --- | --- |
| Uncertain create or lost callback | Look up the original receipt, verify exact identity and inspect provider attempts. Wait for reconciliation. Never create a replacement for an ambiguous result. |
| Authorized, pending or interrupted widget | Check provider state before retry. Do not ask for another payment while unresolved. Preserve the draft and original order. |
| Exhausted checks, REVIEW inbox, wrong binding, multiple captures | Open a restricted exception ticket. Freeze affected sales if systemic. Finance and engineering verify evidence together. There is no approved manual SQL repair or admin override. |
| Paid with failed media | Confirm payment and grants. Resume the same Studio submission and inspect generation state, leases and artifact integrity. Escalate exhausted retries with the existing references. |
| Refund or dispute | Record the provider case, evidence, deadlines and outstanding amounts. Assign a finance owner. No automatic refund, reversal or entitlement change. |

Support verifies account ownership and provides the order reference, amount, currency, status, paid date and fulfillment status from order history. A tax invoice requires an approved invoice process. For cancellation before capture, verify all attempts and delayed callbacks before declaring the case closed. For captured cancellations, partial or full refunds and disputes, finance confirms eligibility, amount, policy version and independent approval. Retain evidence of access and fulfillment privately. Track disputes in the merchant dashboard because the application has no dispute workflow. Record the final decision and reconcile it against provider reports. Existing paid grants continue under current expiry rules. Changes to access after a refund require explicit policy and engineering approval. Merchant onboarding, refund windows, dispute deadlines, invoicing, tax, privacy, retention and customer terms await business approval.

## Pause, recover and roll back

- On anomalies, declare an incident, timestamp the cutoff and set `APP_BILLING_CHECKOUT_ENABLED=false` on every node through controlled configuration and restart. Keep TEST, credentials, plans, required policy and authenticated webhook intake available. Verify new reservations return 503 for eligible new projects, checkout data is absent, existing paid access works, and already opened widgets are reconciled. A pause cannot recall a widget already issued.
- For suspected credential compromise, isolate affected traffic and coordinate revocation with the account owner. Record any outage in verification and reconcile missed deliveries. If durable intake fails, return a retryable failure. Check webhook enablement and reprocess only independently verified events through an approved procedure.
- Monitor `invitemagic.billing.events` by event and `invitemagic.billing.oldest.pending.seconds`, queue age, oldest due work, HTTP failures, review reasons, capture-to-grant gaps and disk capacity. Page immediately for duplicate captures or unauthorized grants. Investigate any sustained delivery failure or stalled queue. Alert routing and thresholds need staging validation.
- Roll back to a verified billing-aware artifact with V010 compatibility and the same account, protected ledger, private roots and immutable assets. For data failure use the [coordinated recovery runbook](INVITEMAGIC_BACKUP_RESTORE_RUNBOOK.md). Reconcile post-checkpoint writes, captures and notifications before reopening. Re-enable checkout only after the incident owner and finance approve the evidence. Preserve the timeline and redacted findings.

## Future live-mode design

An independent approval is required to implement live support and another to activate it. Use a separate merchant identity, environment-specific secret vault, database, network policy, storage, webhook endpoint and provider namespace. Bind the expected merchant account to immutable deployment metadata. Require a protected release flag plus explicit environment and account validation, a reviewed pricing manifest, mode-matching keys, independent rotation secrets and authenticated HTTPS. Reject incompatible settings before startup. Restrict secret retrieval and dashboard roles, record approvals and rehearse pause, rollback, restore, alert delivery and daily settlement close. Include both server validation and the client test-key guard in a future design review. Keep activation blocked until the [acceptance matrix](audit/11D_PAYMENT_READINESS_REPORT.md) is signed off.
