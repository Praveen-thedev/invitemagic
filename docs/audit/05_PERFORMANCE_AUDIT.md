# Performance and rendering audit

## Baseline and conditions

Measurements use the clean audit revision `583585e`, disposable MySQL 8.4.11, Windows, Temurin Java 25.0.4.1, native FFmpeg 9.1, Node 24.19.0, an Intel Core Ultra 7 356H with 16 logical processors and 33,606,553,600 bytes RAM. Browser and regression processes shared the workstation. These are development-run samples. They do not represent production capacity, isolated microbenchmarks, tail latency or container memory requirements.

| Metric | Observed baseline |
| --- | --- |
| Tracked files and bytes | 524 files and 13,229,953 bytes of Git blobs at HEAD. |
| Application source size | 191 Java files with 10,070 nonblank lines, 41 files under frontend/src with 4,289 nonblank lines, including frontend tests; 43 Java test files counted separately. |
| Dependencies | 169 Maven tree entries across scopes. 131 compile/runtime entries. 4 direct frontend runtime and 16 direct dev packages. Frontend lock contains 264 resolved entries, 11 marked non-dev. |
| Repackaged backend JAR | 74,479,978 bytes. |
| Frontend Vite build | 514.61 kB JS, 148.73 kB gzip. 29.57 kB CSS, 7.23 kB gzip. Vite gzip figures are its own output, independent of standalone compression level. |
| JVM startup | Spring logged 30.967 seconds on the packaged browser fixture. |
| Memory | First sampled baseline JVM working set 762,454,016 bytes. Highest in the baseline sample 963,923,968 bytes JVM and 366,641,152 bytes FFmpeg. These are independently sampled process working sets and include JVM and OS overhead. The after fixture had 616,153,088 bytes JVM working set five seconds after readiness and before probe traffic. The workloads differ, so this is an idle snapshot only. Heap and native allocation attribution remain unmeasured. |
| Sampled video CPU | Largest observed FFmpeg process window 11.785 wall seconds and 11.813 accumulated CPU seconds, about one logical core on average over those samples. This excludes unsampled intervals and other encoder/verification processes. |
| Public templates API | Two loopback samples 109.9 ms and 53.0 ms, 3,082-byte response. |
| Representative full sample previews | English Floral Romance first 752.2 ms, repeat 76.9 ms. Royal Gold first 910.5 ms, repeat 19.0 ms. |
| Parallel preview | Six first Hindi Modern Elegance requests all returned 200, 404–448 ms, identical 106,828-byte lengths. Six subsequent serial requests returned 200 in 10–18 ms. |
| Personalized renders | Browser showed English review 1,301 ms and worker 43.711 s, Hindi review 996 ms and worker 39.054 s. These are captured job durations for synthetic combined invitations. |
| Query count | Deterministic service probe displayed 2 active-catalog reads on successful standard-thumbnail fallback. Each invokes the active-template repository. Total per-endpoint SQL and query plans at production cardinality remain unmeasured. |
| Test execution | Full Maven baseline 9 min 55 s, full post-change 9 min 45 s. Fresh Vitest run 5.02 s. Difference is elapsed time on a shared host and has no inferred speedup. |
| Docker size, line/branch coverage | Unmeasured. Docker is unavailable locally, and the POM has no coverage agent configured. |

[Inventory](../../target/audit-restart/inventory.log) · [Build](../../target/audit-restart/frontend-build.log) · [HTTP fixture timings](../../target/audit-restart/browser.log) · [Preview burst](../../target/audit-restart/preview-burst.log) · [Sample summary](../../target/audit-restart/process-summary.log)

## Preview timeout investigation

The public request semaphore bounds in-flight requests. For a cache miss, one owner launches Batik and other callers depend on the same future. After the configured one-second follower wait, a follower receives 503. It leaves the shared render active, so the owner may succeed and the next retry can hit the cache. Different cache keys can still occupy the two render permits. The cache test intentionally stretches the owner beyond the wait and verifies cached success afterwards. The six-caller real HTTP burst did not reach the timeout; this workload does not negate the previously observed timeout on a slower run. Root signal still needed is duration by DB, SVG preparation, transcode and follower wait, plus cap/timeout counts under simultaneous distinct templates. Maintain quality, byte bounds, thread and queue caps. [Cache](../../src/main/java/com/invitemagic/template/PreviewCache.java#L23) · [Timeout test](../../src/test/java/com/invitemagic/template/PreviewCacheTests.java#L69)

The full-suite instrumented regular-preview sample transcodes once over three requests on each build. It measured 955.017 ms cold and 46.810 ms for two warm requests before, and 741.807 ms cold and 44.926 ms for two warm requests after. The change applies to standard thumbnail fallback rather than this path. The regular-preview timing difference therefore has no attributed speedup. [Before Maven measurements](../../target/audit-restart-before.log) · [After Maven measurements](../../target/audit-restart-after.log)

## Rendering and backend improvements to prioritize

- Standard thumbnail fallback repeated the same active lookup before performing cache admission. IM-A03 is the verified low-risk optimization. Warm full previews still validate availability and prepare the SVG digest. Add timings before considering reuse by immutable resource version.
- Static regeneration can create multiple resident Java2D rasters and PDF buffers, and previews and private photo compositing share host capacity. Treat the sampled total as evidence to test budgets and heap before tuning. Private renders do not enter the public preview cache.
- Cinematic frames and process output have byte, dimension, duration, queue and staging ceilings. The worker uses immutable snapshots, lease fencing, local protocols and cleanup on termination. Profile intermediate scratch space and process-tree shutdown under disk-full and container stop conditions. No quality or limits were changed.
- Existing Hikari connect and filesystem guards bound failure modes. Use measured queue time and pool waits before changing servlet or CPU concurrency. Compare query plans using high-cardinality synthetic Studio history before changing indexes.
- A window on high-latency networks and lower-memory mobile remains needed for the browser blob path. Track heap and transfer size alongside conditional generation/consumption of immutable media.

[Before-and-after scoped change](10_OPTIMIZATION_REPORT.md) · [Database plans](06_DATABASE_AUDIT.md)
