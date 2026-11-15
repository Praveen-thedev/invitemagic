# Template catalog integrity verification

## Root cause and implemented policy

Audit finding H02 identified two separate sources of truth: database activity and a renderer resource allowlist. Listing, preview and creation checked only the database; editing checked resource existence without proving that the SVG could render.

The shared policy is now **database active AND allowlisted, installed, placeholder-valid, Batik-renderable SVG**:

- `SvgTemplateRenderer.isTemplateAvailable` renders sample data through the existing placeholder/escaping logic and Batik PNG transcoder. Validation results are cached only for allowlisted codes for the lifetime of the process, since packaged classpath assets are immutable. This is resource validation caching, not preview-image caching.
- `TemplateService` filters the public catalog and supplies one `requireAvailableActiveTemplate` operation used by preview, creation and editing. Invalid/inactive/unavailable requests receive HTTP 400 via the existing ProblemDetail handler. Ownership checks and download behavior are unchanged.
- `TemplateCatalogValidator` checks active database entries at startup without changing them. Default mode warns and hides invalid designs, so an existing mismatch does not stop working ROYAL_GOLD invitations. Set `app.templates.fail-on-unavailable=true` for a strict deployment/startup gate; an active unavailable design then prevents successful startup.
- New integration tests iterate the actual advertised catalog, generate previews and final invitations through the endpoints, download/decode PNGs and open PDFs with PDFBox. Additional tests cover unavailable/inactive requests, no new event/invitation rows on rejection, placeholder/malformed-SVG failures, unsafe paths and strict/warning startup behavior. Existing editing and authentication regression suites remain in use.

No new SVG design, table, migration, authentication, guest or RSVP changes were introduced. Template resource paths still come exclusively from the existing renderer allowlist.

## Verified resources and proposed data correction

| Code | Checked-in resource support | Action |
|---|---|---|
| ROYAL_GOLD | Installed; real preview, PNG and PDF rendering verified by tests | Keep available |
| ROYAL_MAROON | Allowlisted, SVG absent | Hidden/rejected; recommend deactivation until a validated asset is supplied |
| BOTANICAL | Not in the allowlist; no corresponding SVG | Hidden/rejected; recommend deactivation until a validated asset and reviewed allowlist entry are supplied |
| FLORAL_PASTEL | Allowlisted, SVG absent | Hidden/rejected if activated; requires a validated asset before use |

**No existing catalog record was activated, deactivated or rewritten.** The recommended minimal data remediation is for an authorized operator to review and deactivate active BOTANICAL and ROYAL_MAROON records. Alternatively, supply explicitly approved, validated SVG assets and add an allowlist entry where necessary. Deactivation does not require deleting templates or historical invitations. Existing generated downloads remain available under their existing security rules.

Strict mode will intentionally reject the current database until those active mismatches are corrected. Configure strict mode in the deployment environment rather than turning it on blindly against an uncorrected catalog.

## Verification results

Executed `./mvnw.cmd -B '-Dtest=*,!AuthMigrationTests' test`: **BUILD SUCCESS; 54 tests, 0 failures, 0 errors, 0 skipped within the selected suites**, including compilation and seven new tests. The existing 20 authentication/authorization, 13 editing and eight management tests passed. Both new catalog integration tests passed, including actual ROYAL_GOLD preview, final PNG and PDF download decoding. Startup emitted the expected warning for active BOTANICAL and ROYAL_MAROON records; strict-mode rejection and valid-catalog acceptance passed unit tests.

`AuthMigrationTests` was deliberately excluded because it executes DDL against the configured database; no migration change was needed for this fix. No schema change or existing catalog-row modification was performed. Frontend tests were not rerun because frontend code/contracts did not change. `git diff --check` passed.

Local test output is in `target/template-integrity-regression.log`. The initial focused run had 27 passing tests and one new-test error caused by using `imageUrl` instead of the existing creation response's `pngUrl`. That assertion was corrected without changing the API contract; the complete 54-test regression run then passed. The initial log is retained in `target/template-integrity-tests.log`.

## Remaining limits

- Only ROYAL_GOLD has an installed design in this checkout. Filtering is not a substitute for supplying more artwork.
- Asset validation uses sample values and PNG transcoding. The integration test additionally exercises the real final PDF pipeline for every currently advertised design; a deployment should run that test against its intended catalog before release.
- Restart/redeploy after packaged SVG changes to refresh validation results. Database active flags are read on each catalog/selection request and are not cached.
- Preview-image caching, render quotas, initial-generation compensation, storage lifecycle and migration automation are separate audit findings and remain unchanged.
- Tests use the project's configured local MySQL and synthetic rollback/cleanup fixtures; they do not establish production load capacity or exhaustively validate text layout for all inputs.

## Changed files

Modified:

- `src/main/java/com/invitemagic/rendering/SvgTemplateRenderer.java` — bounded, cached validation of allowlisted resources using substitution and Batik.
- `src/main/java/com/invitemagic/template/TemplateService.java` — catalog filtering, shared active/available lookup and mismatch reporting.
- `src/main/java/com/invitemagic/template/TemplatePreviewService.java` — shared selection policy.
- `src/main/java/com/invitemagic/invitation/InvitationService.java` — shared selection policy before event/invitation persistence.
- `src/main/java/com/invitemagic/invitation/InvitationEditingService.java` — shared policy before rendering and again at publication.
- `src/main/resources/application.properties` — documented warning/strict startup setting, default false.

Added:

- `src/main/java/com/invitemagic/template/TemplateCatalogValidator.java` — read-only startup/deployment validation.
- `src/test/java/com/invitemagic/template/TemplateCatalogIntegrityTests.java` — two real endpoint/rendering integration tests.
- `src/test/java/com/invitemagic/template/TemplateCatalogValidatorTests.java` — three startup policy tests.
- `src/test/java/com/invitemagic/rendering/TemplateResourceValidationTests.java` — two renderer validation tests.
- `docs/TEMPLATE_CATALOG_INTEGRITY.md` — this verification summary.

The existing `docs/ARCHITECTURE_AUDIT.md` was read and left unchanged. No push or commit was created.
