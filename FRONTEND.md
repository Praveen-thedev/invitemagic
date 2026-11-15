Frontend implementation
=======================
The frontend is served by Spring Boot at http://localhost:8080/ (no separate build).
Start the application with the existing database and JWT configuration, then run
./mvnw.cmd spring-boot:run. Sign in with an existing registered email/password.
Tokens stay in memory and are cleared on reload/sign-out.

Stage 1: login, searchable/category-filtered catalog, template preview.
Verified in headless Edge before stage 2 implementation.
Stage 2: invitation creator, invitation list, paginated/searchable guest dashboard,
guest creation, RSVP totals, authenticated PNG/PDF downloads.

Verification:
  node scripts/frontend-smoke.cjs
  node scripts/frontend-smoke.cjs --full
  ./mvnw.cmd test
The browser test uses isolated API fixtures and requires Microsoft Edge on Windows.
It covers the main staged flow and mobile overflow, not live API end-to-end rendering.
FrontendTests verifies public frontend resources and protected invitation APIs.
