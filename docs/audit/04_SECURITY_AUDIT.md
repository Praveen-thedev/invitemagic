# Security audit

## Findings by severity

| Severity | Count | Findings |
| --- | ---: | --- |
| P0 | 0 confirmed | No production breach, payment forgery or key disclosure was demonstrated. |
| P1 | 1 | IM-A01, shared proxy network identity and rate budget. |
| P2 | 2 | IM-A02, ingress upload limit contradicts the approved route. IM-SEC02, shared SPA shell lacks a reviewed production CSP outside the strict wedding/public route policy. The latter is a hardening gap without a demonstrated XSS defect. |
| P3 | 0 confirmed | Operational evidence gaps are tracked separately. |

## Boundary evidence

| Concern | Current behavior and review outcome |
| --- | --- |
| Authentication and privilege | BCrypt authentication, JWT signature/issuer/audience and current account lookup. The role and customer ID come from active DB account state. Protected APIs require a bearer header. Refresh/re-login behavior is documented. No cookies carry app authentication, which explains stateless CSRF configuration. Verify proxy/TLS before changing it. |
| Broken object access and IDOR | Owner repository queries and scoped draft, video, asset and order lookups return neutral failures to other accounts. Anonymous artifact retrieval follows guest/share token paths or active immutable publications. The regression suite exercises cross-owner access. Public microsite presentation does not expose raw photo storage paths or complete guest records. |
| Injection, SSRF and XSS | JPA and JDBC query values are parameterized; reviewed use of dynamic identifiers is bounded or allowlisted. Renderer accepts bundled SVG and shaped/escaped user text, with external resources/scripts disabled. Photo input is JPEG/PNG with bounded size/pixels, integrity checks and re-encode. Directions are client links and have scheme validation. React escapes ordinary text. No active HTML interpolation path was identified in the audited flows. |
| FFmpeg | Fixed binaries, argument lists, private staging, explicit file/pipe protocol scope, resource ceilings, timeout/cancellation and process cleanup. Treat distributed FFmpeg package revision and image constraints as release evidence. |
| Token secrecy and headers | Share link secrets are persisted as hashes. Guest website link fragments avoid normal URL transmission of the token; direct guest/share URLs still carry capability tokens. Avoid logging the full path at ingress, CDN, error and browser automation layers. Public wedding uses no-store, no-referrer, noindex and restricted CSP. CSP coverage for other documents requires release verification. |
| Rate and resource protection | JVM admission, cache and renderer bounds are in place. Behind the bundled proxy multiple customers may share budgets. Require trusted topology and effective edge caps. Avoid substituting arbitrary forwarded headers. Photo and video admission already set hard backend bounds; the edge currently uses a smaller general request cap. |
| Payments on separate branch | Secret/key configuration rejects live mode. HMAC uses the stored order ID and exact webhook body, constant-time digest comparison, previous key rotation, owner lookup and independent provider evidence for captured funds. Verified amount and currency and the DB grant transaction prevent a browser from granting features directly. Real provider behavior remains unverified. |
| Secrets and CVEs | Local tracked-text scan reports pattern locations only. The audit revision produced no matches for the common key formats scanned. The separate payment revision produced four known synthetic Razorpay test-fixture matches, at `FakePaymentGateway.java:20` and `PaymentSettingsTests.java:11,15,29`. The scan cannot prove absence of short/generic secrets, ignored configuration or Git history. No credential value is printed. Fresh advisory results and image package findings remain unverified on this machine. [Audit scan](../../target/audit-restart/inventory.log) · [Payment scan locations](../../target/audit-restart/module-imports.log) |

IM-SEC02 acceptance requires a staged CSP and browser checks for HTML, images, blobs, locale/fonts, guest pages and the separate test checkout. Apply restrictive policies without weakening the existing guest/public routes or persisting JWTs or secrets in the frontend. A No-Go can stand even with zero confirmed P0 findings.

[Defect evidence and safe verification](02_BUG_REGISTER.md) · [Security configuration](../../src/main/java/com/invitemagic/auth/SecurityConfiguration.java) · [Request filter](../../src/main/java/com/invitemagic/auth/AuthRequestFilter.java) · [Release gates](08_PRODUCTION_READINESS.md)
