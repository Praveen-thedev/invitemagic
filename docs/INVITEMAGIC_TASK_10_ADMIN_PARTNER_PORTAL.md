# InviteMagic — Task 10: Admin and Wedding Partner Portal

Version 1.0 | Proposed branch: `feat/admin-partner-portal`

## 1. Objective and prerequisites
Build the operational layer for InviteMagic's hybrid self-service and assisted-service business. Inspect the repository, existing admin/authentication/billing/entitlement modules, latest migrations and Task 7–9 reports before implementation. Verify prerequisite commits, tests and clean working tree; report blockers rather than silently replacing existing services. Task 9 test-mode payment integration is not evidence of live payment readiness. Keep live payments disabled unless separately approved. Reuse the existing Spring Boot modular monolith, React frontend, MySQL and Flyway. Confirm actual versions from the repository.

## 2. Scope and phases
- 10A: Internal admin portal, operational visibility, customer support, catalog and assisted order management, audit and access controls.
- 10B: Invite-only partner portal, referral attribution, assisted customer orders and commission ledger. Start only after 10A review.
- 10C (deferred): Automated payouts, accounting integrations, advanced analytics and self-service partner onboarding. No money movement in 10A/B.

## 3. Roles and authorization
Reuse the existing identity and permission model; do not introduce a competing login system. Define least-privilege permissions for administrator, support operator, finance reviewer, catalog manager, partner owner and partner staff as needed. Enforce permissions and resource scope on every backend endpoint; UI hiding is not authorization. Deny by default. A partner sees only records explicitly associated with their organization and approved by the customer. Staff cannot cross partner boundaries. Customers retain ownership of their invitations and assets. No impersonation in MVP. Sensitive actions require explicit confirmation, reason and audit records; use step-up authentication for high-risk actions where supported. Provision first admin securely through a documented out-of-band mechanism, never public registration or default credentials. Test authorization matrix including cross-account IDs, guessed URLs, revoked memberships and stale sessions.

## 4. Admin screens
- Dashboard: date range, orders by status, captured gross payments, refunds, net collected, active customers, generation successes/failures, pending support cases and partner-attributed orders. Label test vs live, currency, timezone and metric definitions. Do not label collected funds as profit or settled cash.
- Customers: paginated search, account status, invitation/order summary, minimal contact details, support workflow. No unrestricted access to private couple photos or guest lists. Mask PII by default; authorized access is purpose-limited and audited.
- Orders and payments: gateway IDs, amount in minor units, package snapshot, payment status, fulfillment status, reconciliation issues. Never manually mark unpaid orders paid; use verified existing payment service. Refunds only through existing approved workflow, with authorization, idempotency and reconciliation; if unavailable provide read-only status and support escalation.
- Rendering operations: job state, attempts, sanitized errors, timestamps, queue health; retry only eligible failed jobs through existing service, preserving limits and idempotency. No arbitrary shell commands or raw filesystem paths.
- Catalog: family metadata, version and asset availability, localized thumbnails, activation controls. Preserve pinned versions and prior invitations. Clearly distinguish card and cinematic activation if independent. Do not expose a generic SQL console or permit arbitrary SVG/script uploads.
- Assisted orders: create a draft on behalf of consenting customer using explicit ownership assignment or secure claim flow; customer reviews details, pays through normal checkout and retains access. No shared passwords. Track intake, awaiting review, awaiting payment, fulfillment, delivered, cancelled. Avoid duplicate orders.
- Partner management (10B): invite, approve, suspend and revoke partner access, view attributed orders and commission ledger; no direct payout.
- Audit: searchable append-only events with actor, action, subject, timestamp, outcome, correlation ID and redacted metadata. No secrets, passwords, raw payment data or photo contents. Restrict export and audit access.

## 5. Partner experience (10B)
Target wedding planners, photographers, studios and invitation shops. Invite-only onboarding with organization name, contact and agreement acceptance; collect only necessary information. Partner dashboard shows attributed orders and their fulfillment status, shareable referral link/code, assisted customer creation with consent, and estimated/eligible commission. Referral code is opaque or validated, attribution is server-side and locked at order creation; reject self-referrals and unauthorized reassignment; define attribution precedence and expiry in configurable policy. No customer contact/guest list export by default. Partner suspension blocks new activity and access without altering customer ownership or valid historical entitlements. Customer can access and manage their invitation independently. Do not expose another partner's commissions or private customer data.

## 6. Commercial model and ledger
Use a configurable illustrative commission policy (e.g. 15% of eligible net package value excluding tax, discounts and refunded amounts, subject to business approval). Store integer minor units, currency and policy version at purchase. Clearly define rounding, partial refunds, eligibility/hold period and attribution. Accrue only after verified captured payment and approved eligibility; reverse proportionately on refund or chargeback, handle out-of-order and duplicate events. Ledger entries are append-only with unique source event keys and transactionally consistent with state. Distinguish estimated, pending, eligible, reversed, and externally recorded payout if an existing approved workflow exists. No automated payouts, bank detail collection or partner wallets. Finance can export authorized ledger summaries for manual review; never pretend a payout happened. Test/live data must never mix. Tax and commission contract require professional review before launch.

## 7. Persistence and API contracts
Inspect existing schema and services first; proposed concepts (not mandatory new tables): partner organizations, memberships, invitations to join, referral attribution, commission policy versions/ledger, support cases, audit events. Use next available forward Flyway migration only if needed; preserve prior migrations, identifiers, historical data and customer access. Add foreign keys, uniqueness, indexes, optimistic locking and transaction boundaries. Avoid destructive migrations. APIs under existing versioning conventions, e.g. `/api/v1/admin/dashboard`, `/admin/customers`, `/admin/orders`, `/admin/render-jobs`, `/admin/templates`, `/admin/audit`, `/partner/dashboard`, `/partner/referrals`, `/partner/orders`, `/partner/commissions`. Use bounded pagination, allowlisted sort/filter, request validation, existing localized error format and appropriate 401/403/404/409. Commands use idempotency keys where appropriate. DTOs must explicitly allowlist fields. CSV exports neutralize spreadsheet formulas, minimize PII and enforce size limits. Avoid N+1 queries; document query plans for key dashboard queries.

## 8. Frontend and UX
Separate route groups `/admin` and `/partner` with dedicated layouts, route guards and responsive navigation. Keep customer application unaffected. Admin navigation: Overview, Customers, Orders, Rendering, Templates, Support, Partners (10B), Audit. Partner navigation: Overview, Referrals, Assisted Orders, Commissions, Settings. Provide loading, empty, error, permission denied, retry and confirmation states. Use existing component library and English/Hindi localization. Support keyboard navigation, focus management, accessible labels and mobile layouts. No fake analytics or placeholder buttons presented as working features. Use synthetic fixture data only for screenshots/tests.

## 9. Security, privacy and operational safety
Reuse authentication, CSRF/CORS/session policies, rate limits, storage and entitlement checks. Enforce scope in query/service layers, not only controller. Prevent IDOR, mass assignment, injection, XSS, unsafe exports, replay, race conditions and privilege escalation. Do not log tokens, gateway secrets, guest details or private media. Protect audit records from normal edit/delete operations. No public admin registration. Review data retention and account deletion interactions; retain financial/audit records only under approved policy. Dashboard aggregations must not degrade rendering throughput; paginate and bound expensive queries. Use existing observability, expose no private management endpoints publicly. No real customer data in fixtures or reports.

## 10. Implementation sequence
1. Inventory repository and write baseline findings, permission matrix and scope decisions.
2. Implement 10A authorization and audit foundation, migrations if needed, read-only dashboard and operations queries.
3. Add permitted support/catalog/assisted-order commands with transactional tests and audit.
4. Build admin UI, localization and browser acceptance; rebuild Spring-served frontend assets; stop for review.
5. After explicit 10A approval, implement 10B partner onboarding, scoped APIs, referral attribution and commission ledger; then partner UI and tests.
6. Run full regressions, package build, isolated database migration checks, and hosted CI/Docker where available. Report anything not run. Do not commit, push, merge or deploy automatically.

## 11. Acceptance tests
- Existing customer login, invitation creation, drafts, PNG/PDF/MP4 generation, microsite, RSVP, and checkout remain functional.
- Admin role sees permitted metrics; normal customer and partner cannot access admin API or UI.
- Support/catalog/finance permissions remain distinct; all sensitive mutations create redacted audit events.
- Failed job retry cannot exceed configured limits or duplicate work; unauthorized retries denied.
- Catalog activation preserves historical media and pinned versions.
- Assisted orders require customer consent/ownership, normal payment verification and idempotency.
- Partner A cannot read or mutate partner B records, even via direct API IDs; suspended partner loses access.
- Duplicate/out-of-order verified payment/refund events do not double accrue commission; partial refunds and rounding tested; test-mode data isolated.
- Admin and partner screens work on desktop/mobile and English/Hindi; keyboard and error-state checks pass.
- Full backend/frontend tests, browser acceptance, migration from previous schema, security regression and performance measurements documented. No live money movement.

## 12. Implementation report
Write `docs/INVITEMAGIC_TASK_10_ADMIN_PARTNER_PORTAL_REPORT.md` with baseline commit, prerequisite status, exact phases completed, changed files, role/permission matrix, schema/API changes, metric definitions, commission examples and rounding, screenshots using synthetic data, test commands and counts, observed failures/skips, security review, deployment/rollback instructions and remaining release gates. Include screenshots of admin dashboard, order detail, catalog operations and (if approved and implemented) partner dashboard and commission ledger. Distinguish locally tested from hosted CI or production verification. Rollback must preserve financial/audit history and customer ownership; document compatible release strategy, no destructive schema rollback.

## 13. Release gate
10A requires human acceptance, authorization review and CI before 10B. Task 11 production launch requires approved payment policies, merchant onboarding, security/privacy review, hosted CI, Docker deployment verification, backup/restore, monitoring and a small customer pilot. This spec makes no claim that Tasks 7–9 are completed or that any gateway, tax or commission policy is approved.
