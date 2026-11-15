# Remediation 02: public preview performance and protection

Verified on 15 November 2026 against the existing Java 25 / Spring Boot 4.1.2 application and configured local MySQL. Addresses audit H01 for `GET /api/v1/templates/{templateCode}/preview`.

## Inspection and scope

The H02 catalog remediation was present: only active templates passing the allowlisted renderer's resource/placeholder/renderability checks were advertised. ROYAL_GOLD is installed. BOTANICAL and ROYAL_MAROON remain active database mismatches, are reported at startup, and are hidden/rejected. No catalog records were changed in this task.

Previously, each preview call queried the template and ran Batik inside a read-only transaction. The controller's public one-hour HTTP cache header did not cache origin rendering work. `AuthRequestFilter` did not rate-limit templates. There were no preview render/output/admission limits.

Inspected TemplateController, TemplatePreviewService, TemplateService, SvgTemplateRenderer, InvitationTemplateRepository, AuthRequestFilter, SecurityConfiguration, existing tests and pom.xml. No existing cache dependency was declared. This implementation uses a small explicitly bounded in-memory cache and standard Java concurrency primitives; no new dependencies, Spring-wide cache configuration, schema changes, queue, Redis or microservice were introduced.

Authentication filters, security allowlists, private ownership checks, guest/RSVP code, private InvitationRenderer, invitation file storage and frontend code are unchanged. The new PNG cache is used only for public sample previews, never personalized/customer invitation assets. No commit or push was created.

## Request flow and transaction boundaries

1. Existing Spring Security processing still runs. A dedicated MVC interceptor applies only to preview routes and checks the remote-address budget before controller/database/render work.
2. Preview service tries to acquire a request permit immediately; saturation returns **503** without queueing for admission.
3. Every admitted request, including a cache hit, reads the current active database template through `TemplateCatalogReader`. Its methods use short `@Transactional(readOnly=true)` transactions and perform no resource validation or transcoding.
4. `TemplateService` checks resource availability after the reader returns. The H02 one-time resource validation now uses the same bounded PNG renderer as previews. A temporary 503 is not memoized as a permanently unavailable design.
5. The service generates the public sample SVG, calculates a revision-sensitive key and checks the byte cache. A miss has one loader per key; concurrent followers share its result.
6. A loader obtains a render permit immediately or returns 503, renders within configured size limits, and publishes valid output to the cache. Each caller receives a defensive array copy.
7. Permits are released on success and exception paths. Failures are not cached.

`TemplatePreviewService.generatePreview` uses `Propagation.NOT_SUPPORTED`, including when called from an existing transaction. A test verifies no active transaction during real transcoding and that an outer caller transaction resumes afterwards. Normal endpoint calls finish the reader transaction before rendering. As with any suspended transaction, an already-open caller transaction can retain its own connection; no outer transaction is introduced by the preview controller. Initial private invitation generation's separate transaction/lifecycle behavior is outside this remediation.

Successful preview responses now use **`Cache-Control: no-store`**. The interceptor sets no-store on errors too, including 429. This deliberately replaces the former public one-hour browser/proxy caching: a new request must reach the server so active/inactive changes cannot be bypassed by an HTTP cache. Server-side PNG caching remains enabled. Previously cached responses from older deployments may remain in a browser/CDN until their former TTL expires or an operator purges them.

## Cache strategy, key and invalidation

`PreviewCache` implements access-order LRU eviction, expire-after-write, byte-weight and entry limits, and per-key single-flight loading. It contains only String keys, PNG byte arrays, timestamps and bounded in-flight futures—no database entities/JPA proxies, customer fields, tokens or personalized assets.

Key format:

```text
preview-png-v1:<templateCode>:<SHA-256(rendered sample SVG UTF-8)>:<maxWidth>:<maxHeight>:<maxPixels>
```

The digest covers the actual allowlisted resource content after sample substitution, including sample names/date/venue and SVG styling. Different content produces a different key even with the same template code. Width/height/pixel settings and a rendering-contract version prefix distinguish rendering policies. Template name/category changes do not change image content and need no new PNG key. There is no revision column or schema change.

- **Activity changes:** database activity is checked on every request before cache access. Deactivation denies access immediately at the next lookup, even if bytes remain cached. Already returned/in-flight responses cannot be recalled. There is no database entity/activity cache.
- **Resource/sample changes:** changed SVG content gets a new digest. Old revision entries remain bounded by LRU/weight/TTL and are never selected for the changed content.
- **Deployments/settings:** process restart discards cache, in-flight state and H02 availability memoization. Deploy packaged SVG/configuration changes via restart/redeploy, not in-place classpath mutation. The immutable-resource availability check remains process-scoped. Bump `preview-png-v1` when changing rendering semantics within a running cache design; renderer/library upgrades already restart this in-memory cache.
- **Expiry:** one hour after write by default; reads do not extend lifetime. Expired entries are removed lazily on cache accesses. Idle expired entries can remain allocated until the next access, within hard byte/entry bounds.
- **Eviction:** least recently used entries are removed until both limits are satisfied. A PNG larger than cache byte capacity is returned safely but is not retained. PNGs exceeding the output-size limit are rejected, not cached.
- **Array ownership:** loader output is copied into private storage; cache hits and shared-flight returns are copied for each caller. A caller cannot mutate another caller's result or the retained cache entry.
- **Single flight:** identical concurrent misses share a future. Followers wait at most the configured interval; a timed-out/interrupted follower receives 503 and never cancels the owner. Exceptions remove the in-flight key and permit a later retry. In-flight distinct keys are also bounded.

The cache is intentionally narrow and does not enable caching on unrelated services. Caffeine/Spring Cache was considered; this small explicit cache avoids adding a dependency and keeps byte accounting, bounded single-flight state and follower timeout behavior in one tested component.

## Rate limiting and safe client identity

`PreviewRateLimiter` is registered only for `/api/v1/templates/*/preview`. It uses a separate fixed-window budget for each **`request.getRemoteAddr()`**, shared across that client's preview codes, not across unrelated endpoints. It never reads or parses client-supplied `X-Forwarded-For` or `Forwarded` headers. Existing auth and RSVP/share budgets are unchanged.

Default limit: **60 preview requests per client per 60-second fixed window**. Warm cache hits, invalid codes and unsuccessful preview attempts also consume the budget. Exceeding it returns **HTTP 429**, a sanitized `application/problem+json` response, `Cache-Control: no-store`, and `Retry-After: 60`. HEAD is counted if it reaches the interceptor; existing security method policy is unchanged.

State is bounded to 10,000 client identities. Windows use monotonic time. Ordered fixed-window starts allow removal of only the expired prefix rather than scanning all active identities on every request. If full with unexpired clients, new identities receive 429 until capacity expires; active budgets are not evicted to allow a bypass.

Behind a proxy/NAT, users with the same server-observed address share a budget. Configure a trusted ingress/container address policy and restrict direct backend access before enabling forwarded-address rewriting. This component does not install a ForwardedHeaderFilter or blindly trust headers. Multiple instances each have independent budgets; restarts reset them. Production scale-out requires an edge/shared limiter. Fixed windows permit boundary bursts, so request/render admission limits remain necessary.

## Resource protection and defaults

All settings are under `app.preview` in application.properties and are validated at binding time. JVM-local state is not persisted.

| Setting | Default | Purpose |
|---|---:|---|
| `cache-ttl-seconds` | 3600 | Expire after write |
| `cache-max-bytes` | 16777216 (16 MiB) | Retained PNG payload weight |
| `cache-max-entries` | 32 | Bound entries/metadata |
| `max-png-bytes` | 2097152 (2 MiB) | Bound encoded PNG output while writing |
| `max-svg-bytes` | 1048576 (1 MiB) | Reject oversized sample SVG input before transcoding |
| `max-width` | 1600 | Maximum Batik output width |
| `max-height` | 2000 | Maximum Batik output height |
| `max-pixels` | 4000000 | Check image allocation pixel count |
| `max-concurrent-renders` | 2 | Immediate semaphore admission; no render queue |
| `max-concurrent-requests` | 16 | Bound preview service calls including coalescing followers |
| `coalesce-wait-millis` | 1000 | Bound follower wait on an existing render |
| `requests-per-window` | 60 | Per observed client |
| `rate-window-seconds` | 60 | Fixed window length |
| `rate-max-clients` | 10000 | Bound limiter identities |

`PreviewPngRenderer` preserves the allowlisted SVG and escaping/substitution pipeline. Batik maximum width/height hints downscale overly large designs; the overridden image allocation additionally rejects dimensions/pixel counts beyond the limits. ROYAL_GOLD's existing 1080×1350 dimensions fit without downscaling. A bounded output stream stops encoding when the PNG limit is exceeded; input and output streams use try-with-resources. Invalid/unrenderable/oversized designs receive HTTP 400 using the existing exception handler. Rate exhaustion is 429; request/render saturation or follower timeout is 503.

Limits bound encoded payloads and concurrent work, **not the entire JVM heap**. Batik's render tree/intermediate buffers, array copies, HTTP responses and existing private invitation work also consume memory. Tune JVM/container heap and servlet thread budgets together. Keep preview request admission well below available servlet threads. A slow client may retain response bytes after the service permit is released; configure server/ingress connection and response timeouts.

## Tests and executed results

Executed commands in the repository root:

```powershell
.\mvnw.cmd -B -DskipTests compile
.\mvnw.cmd -B '-Dtest=PreviewCacheTests,PreviewRateLimiterTests,TemplatePreviewServiceTests,PreviewPerformanceIntegrationTests,PreviewPngRendererTests,TemplateCatalogIntegrityTests,TemplateResourceValidationTests' test
.\mvnw.cmd -B '-Dtest=*,!AuthMigrationTests' test
git diff --check
```

| Check | Actual outcome | Local output |
|---|---|---|
| Explicit backend compile | BUILD SUCCESS, exit 0, 8.150 s | `target/preview-compile.log` |
| Focused preview/resource/catalog tests | BUILD SUCCESS, 18 tests, 0 failures/errors/skipped, 34.647 s | `target/preview-focused-tests.log` |
| Final backend regression, including compilation of final source and two additional boundary tests | BUILD SUCCESS, **70 tests, 0 failures, 0 errors, 0 skipped within selection**, 1:32 min | `target/preview-regression-tests.log` |
| Diff whitespace check | Passed | Console |

Final suite breakdown:

| Suite | Passed |
|---|---:|
| AuthenticationAuthorizationTests | 20 |
| AuthRequestFilterTests | 2 |
| InvitationEditingTests | 13 |
| InvitationManagementTests | 8 |
| InvitationRepositoryTests | 1 |
| InvitemagicApplicationTests | 1 |
| FrontendRoutingTests / FrontendTests | 2 |
| TemplateCatalogIntegrityTests | 2 |
| TemplateCatalogValidatorTests | 3 |
| TemplateResourceValidationTests | 2 |
| PreviewCacheTests | 5 |
| TemplatePreviewServiceTests | 2 |
| PreviewRateLimiterTests | 1 |
| PreviewPerformanceIntegrationTests | 5 |
| PreviewPngRendererTests | 3 |
| **Total** | **70** |

Sixteen new tests cover cache reuse and defensive copies; content revision changes; expiry/LRU/weight/entry eviction; failed-load retry; coalescing; follower timeout without owner cancellation; bounded in-flight keys and request admission; rate state expiry/capacity; distinct clients and spoofed forwarded headers; valid real PNGs; deactivated/invalid selection; 429 and unrelated endpoint isolation; caller-transaction suspension; PNG/input/pixel rejection; semaphore recovery and controlled burst rejection.

The five new integration tests use Spring MVC with the real security chain, the configured MySQL reader, real Batik rendering, and narrowly scoped spies to count transcodes, vary sample revisions, assert transaction state and simulate a repository returning inactive. They do not deactivate existing production/catalog rows. Existing catalog tests additionally generate/decode PNG and PDF invitations for every advertised template. Existing auth/editing/management suites verify ownership, generation/download routes, sharing, RSVP and guest behavior.

`AuthMigrationTests` is deliberately excluded because it executes CREATE TABLE against the configured datasource; no migration was needed for this remediation. This one excluded test is distinct from Maven's zero skipped count within the selection. Tests use the project's existing synthetic rollback/cleanup fixtures and temporary assets. No schema changes were run. No frontend browser/unit suite or production load test was executed; frontend code was unchanged. Existing deprecation/dynamic-agent warnings are not new test failures.

## Measured evidence

Final regression run, real ROYAL_GOLD PNG through security/MVC/MySQL/Batik in local MockMvc:

```text
PREVIEW_MEASUREMENT cold_us=479837 warm_two_total_us=27889 actual_transcodes=1 requests=3 png_bytes=163673
PREVIEW_BURST clients=8 render_limit=1 completed=1 rejected_503=7
```

- Cold cache request: **479.837 ms**.
- Two warm requests combined: **27.889 ms**, arithmetic mean **13.945 ms/request** (about 34× below this cold request).
- All three returned the same valid **163,673-byte PNG**, with **one actual preview transcode**. At the previously inspected render-on-every-call behavior, those three endpoint calls would each transcode; this is a work-count comparison, not an independently measured pre-change latency benchmark.
- Six simultaneous identical service requests all returned identical bytes with one transcode, verified by the renderer spy.
- A separate eight-thread, one-render-permit burst completed one real render and immediately rejected seven with 503. The production default is two permits; the test intentionally sets one to demonstrate admission.

The earlier focused run measured 572.643 ms cold and 35.340 ms combined for two warm requests, also one transcode. These are small controlled local measurements with JVM/DB/instrumentation effects, not p95/p99, throughput, browser/network latency or a production SLA. Warm requests still pay the database activity lookup and small SVG/key/copy costs. H02 resource availability validation can perform a separate one-time sample transcode at startup or first availability check; that validation is bounded by the same renderer, and is not a per-request preview cache hit cost.

## Changed files

Modified:

- `src/main/java/com/invitemagic/template/TemplateController.java` — no-store HTTP response policy.
- `src/main/java/com/invitemagic/template/TemplatePreviewService.java` — transaction suspension, request admission, content key and preview cache.
- `src/main/java/com/invitemagic/template/TemplateService.java` — delegate database work to a short transaction before resource validation.
- `src/main/java/com/invitemagic/rendering/SvgTemplateRenderer.java` — run one-time availability validation through the bounded PNG renderer; preserve allowlist and escaping.
- `src/main/resources/application.properties` — documented configurable preview defaults.

Added:

- `src/main/java/com/invitemagic/template/TemplateCatalogReader.java`
- `src/main/java/com/invitemagic/template/PreviewProperties.java`
- `src/main/java/com/invitemagic/template/PreviewCache.java`
- `src/main/java/com/invitemagic/template/PreviewRateLimiter.java`
- `src/main/java/com/invitemagic/template/PreviewConfiguration.java`
- `src/main/java/com/invitemagic/rendering/PreviewPngRenderer.java`
- `src/test/java/com/invitemagic/template/PreviewCacheTests.java`
- `src/test/java/com/invitemagic/template/TemplatePreviewServiceTests.java`
- `src/test/java/com/invitemagic/template/PreviewRateLimiterTests.java`
- `src/test/java/com/invitemagic/template/PreviewPerformanceIntegrationTests.java`
- `src/test/java/com/invitemagic/rendering/PreviewPngRendererTests.java`
- `docs/REMEDIATION_02_PREVIEW_PERFORMANCE.md`

## Remaining risks and deployment limitations

1. **Node-local protection:** cache, request/render permits and rate budgets are per JVM, reset on restart and multiply across replicas. Add reviewed edge/shared controls before scale-out; this task introduces no Redis.
2. **No hard Batik cancellation:** owner rendering runs synchronously. The follower timeout does not kill an active transcode. Admission bounds how many such operations run; pathological trusted SVG complexity could still occupy those permits for a long time. Keep templates trusted and deployment-smoke-tested, and use container resource limits/monitoring. This is not a sandbox for arbitrary SVG uploads.
3. **Input provenance:** the public endpoint accepts a template code, never raw SVG or a filesystem path. Classpath SVG construction and Batik internals are not a general hostile-content memory parser; the byte/pixel/output limits do not prove constant-memory rendering of arbitrary adversarial templates. Private rendering remains unchanged.
4. **Proxy identity:** NAT/shared proxy clients can share a budget; enabling untrusted forwarded-header rewriting outside this component would undermine address safety. Verify ingress/container policy and direct-access restrictions in deployment.
5. **Fail-closed state capacity:** an attacker with many observed addresses can fill the bounded limiter and temporarily deny new preview identities. Existing non-preview endpoints retain their separate budgets and routing.
6. **Bounded waiting, not a capacity SLA:** tune preview request permits below the deployed servlet-thread budget and configure DB/ingress timeouts. Database queries still occur on hits and may be slow independently of PNG rendering. Overload returns 503 instead of creating an unbounded queue.
7. **Catalog/data mismatch remains:** BOTANICAL and ROYAL_MAROON records were not rewritten. H02 filtering and startup warnings remain; strict catalog deployment mode still requires an authorized data/asset correction.
8. **Other audit findings:** initial private generation compensation, durable storage, migration lifecycle and production deployment/recovery remain separate work. This remediation does not claim to resolve them or establish whole-application denial-of-service immunity.
