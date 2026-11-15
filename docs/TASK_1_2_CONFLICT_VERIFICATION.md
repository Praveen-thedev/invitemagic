# Task 1 + Task 2 conflict resolution verification

Date: 15 November 2026. Branch: `fix/preview-performance`.

## Initial Git state and cause

Inspected branch, status, stash list, unmerged file list and index conflict stages. Four paths were unmerged: SvgTemplateRenderer, TemplatePreviewService, TemplateService and application.properties. Task 2 helper classes/controller/tests were already staged. `stash@{0}` was present as `WIP - Task 2 Preview Performance`.

The current branch pointed to initial commit `4dada6d`, while `fix/template-catalog` pointed to Task 1 commit `b33f6ae`. Consequently this was not just a four-file conflict: the working branch also lacked Task 1's invitation creation/editing changes, startup validator, three test classes and two documentation files. Those specific missing files were restored from `fix/template-catalog` into the working tree without switching branches, resetting history or reapplying the stash.

## Semantic resolution

| File | Preserved behavior |
|---|---|
| SvgTemplateRenderer.java | Existing classpath allowlist, XML escaping, placeholder substitution/rejection and invitation render signatures; bounded per-code availability memoization; sample renderability checks through the Task 2 bounded PNG renderer. Unknown/null codes are rejected before resource lookup; transient 503 is not cached as unavailable. |
| TemplatePreviewService.java | Constructor/field wiring to TemplateService, active/resource validation before each cache hit, sample-only revision-sensitive cache, single-flight coalescing, request admission and transaction suspension. Removed obsolete direct repository/transcoder block left by the conflict. |
| TemplateService.java | Task 1's availability filter and DTO/preview URL mapping, shared selection and startup mismatch reporting; Task 2's short database reader transactions before resource validation. Restored missing imports and the catalog filter that an automatic text merge had omitted. |
| application.properties | Existing datasource credential placeholders, JWT settings, storage, validation-only schema policy and application settings; Task 1 startup validation flag and all Task 2 cache/rate/render limits. No secret values copied into source or documentation. |

Also restored, unchanged from Task 1 branch:

- InvitationService.java and InvitationEditingService.java, so creation/editing use the shared active-and-available selection policy.
- TemplateCatalogValidator.java, preserving warning/strict startup modes without database mutation.
- TemplateCatalogIntegrityTests.java, TemplateCatalogValidatorTests.java and TemplateResourceValidationTests.java.
- docs/ARCHITECTURE_AUDIT.md and docs/TEMPLATE_CATALOG_INTEGRITY.md.

Reviewed Task 2's PreviewPngRenderer, PreviewCache, PreviewConfiguration, PreviewProperties, PreviewRateLimiter, TemplateCatalogReader and TemplateController. Preview properties are registered once, renderer dependencies are constructor-injected, and the interceptor is confined to the public preview route. Cache entries contain PNG bytes and scalar metadata, not JPA entities; defensive copies, TTL/weight/entry bounds, coalescing, follower timeouts, output/pixel limits and semaphores remain intact. The current active database lookup still precedes cache access. Client identity remains server-provided remote address rather than client-supplied forwarded headers.

No changes were made to authentication, customer authorization, guest/RSVP code, the private InvitationRenderer, dependencies or schema. No new designs or catalog data changes were introduced. The restored invitation services match the Task 1 branch exactly.

## Fresh verification

Compilation: `./mvnw.cmd -B -DskipTests compile` — **BUILD SUCCESS**, exit 0, 6.078 s. Output: `target/conflict-resolution-compile.log`.

Regression command: `./mvnw.cmd -B '-Dtest=*,!AuthMigrationTests' test` — **BUILD SUCCESS**, exit 0, 1:14 min; **70 tests, 0 failures, 0 errors, 0 skipped within selection**. Fresh output: `target/conflict-resolution-tests.log`.

Passed suites include 20 authentication/authorization tests, two auth-filter tests, 13 invitation-editing tests, eight invitation-management tests, repository/context/frontend-serving regression tests, seven Task 1 catalog/resource/startup tests and 16 Task 2 cache/rate/render/integration tests. Spring contexts started successfully, exercising dependency injection, configuration binding and endpoint mappings.

`AuthMigrationTests` is deliberately excluded because it executes DDL against the configured datasource; no schema migration is required for resolving these source conflicts. Tests use existing synthetic rollback/cleanup fixtures and temporary render outputs. Frontend/browser tests were not run; frontend source is unchanged.

Task 1 verification covers only active/renderable catalog entries, missing/unsupported/inactive selection errors before persistence, ROYAL_GOLD preview and final PNG/PDF decoding, malformed SVG/placeholder/path rejection, startup mismatch/strict-mode behavior and editing availability checks.

Task 2 verification covers cached repeat requests, content revision keys, deactivation before cache access, concurrent identical request coalescing, cache TTL/weight/LRU/entry limits and copy safety, bounded in-flight/request/render work, 429 client budgets/identity spoofing resistance, 503 saturation/timeouts, output/pixel limits and rendering without an active database transaction. Existing auth/ownership/sharing/guest/RSVP/generation/edit/download tests provide regression coverage.

## Git completion and remaining limits

No branch switch, stash reapplication/deletion, commit, push, history rewrite or broad accept-ours/accept-theirs operation was performed. The reviewed conflict resolutions and restored Task 1 files are staged after verification; the original stash is retained as a recovery copy. This restores functionality in the working branch without changing its ancestry: the Task 1 commit is not automatically made an ancestor by copying its files.

Existing deployment limitations remain: only ROYAL_GOLD has an installed resource; BOTANICAL/ROYAL_MAROON require an authorized asset/data correction. Cache/rate state is node-local, and Batik has no hard cancellation deadline. These are documented in the Task 1 and Task 2 reports, not regressions introduced by conflict resolution.
