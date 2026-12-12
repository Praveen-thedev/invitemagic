# Architecture audit

## Audited revisions

The clean restart began at `refactor/production-hardening`, commit `583585e`, the Task 8 merge. That revision has 191 main Java files, 43 Java test files and 41 files under `frontend/src`. The locally available payment implementation is a separate revision, `feat/Payment-monitization` at `1fa2a8f`. Its nine billing classes, Studio checkout adapter, UI, tests and V010 are a separate review surface. This audit does not promote it to the hardening branch.

Java 25 and Spring Boot 4.1.2 run an MVC modular monolith. The effective Maven graph uses Hibernate 7.4.13.Final, Flyway 12.4.0, Connector/J 9.7.0, Batik 1.18 and PDFBox 3.0.8. The browser uses React 19.3.1, TanStack Query 5.107.1, React Router 7.18.5, TypeScript 6.0.3 and Vite 8.3.8. MySQL 8.4.11 and FFmpeg 9.1 were available locally. [Maven](../../pom.xml) · [Resolved tree](../../target/audit-restart/maven-tree.txt) · [Frontend manifest](../../frontend/package.json)

## Module and entry-point inventory

| Area | Java files | Interfaces and responsibilities |
| --- | ---: | --- |
| Application/bootstrap, SPA controller, customer, database, validation | 7 | Boot entry point; SPA deep links; customer ownership; migration inventory and bounded JSON/text parsing |
| Auth | 17 | `/api/v1/auth/*`, `/api/v1/me`; bearer JWT decode, BCrypt, current-account DB lookup, ownership principal, exception localization and network budgets |
| Template/catalog | 13 | `/api/v1/templates` list, PNG preview and thumbnail; catalog availability, active DB row, classpath manifests, byte-bounded cache and render admission |
| Invitation and generation | 23 | `/api/v1/invitations` create, edit, read, downloads; merchant-independent idempotency, lease fencing, split claim/render/publish and copy-on-write editing |
| Event and ceremonies | 10 | Wedding and ceremony persistence; owner schedule revisions and reorder |
| Messaging | 10 | Captions, hashtag suggestions and localized saved messages including Hinglish |
| Guests, RSVP and sharing | 20 | Guest CRUD, bounded CSV import, token issue and revoke, RSVP rules and idempotency; public token routes remain separate from owner routes |
| Studio | 6 | Owner-scoped draft, revision, private fingerprint, finalization/retry and attach schedule/message/video |
| Cinematic | 39 | Storyboards, optional music, preview stills; versioned render snapshots, job admission, lease worker, FFmpeg/FFprobe and bounded HTTP ranges |
| Personalization and rendering | 12 | Draft portrait consent, bounded decode/EXIF normalization, private storage, pinned design; SVG → PNG → PDF and shared shaped text |
| Microsite | 5 | Owner site drafts and private review; explicit immutable publication and public guest/media routes under separate privacy policy |
| Storage | 29 | Repository/adapter split, immutable keys and checksums, staging and publish, retention/migration operations and readiness |
| Billing on payment branch | 9 plus adapter | Packages, owner orders, signed callback/inbox, authoritative payment fetch, grants, recovery scheduler, Razorpay test adapter; no live mode |

The frontend modules mirror this split. `AppRoutes` composes browser entry points, the in-memory session feeds the typed API client, TanStack Query handles loading/caches, and the Studio hook owns revisions and debounce. Vite and the legacy archive, Spring static bundle, and Nginx static build are separate build/runtime paths. [Application routes](../../frontend/src/app/App.tsx) · [Production profiles](../../src/main/resources/application-storage-production.properties)

```mermaid
flowchart LR
    B[Browser] --> S[Spring MVC and security]
    S --> M[Domain modules]
    M --> D[(MySQL)]
    M --> P[PNG and PDF pipeline]
    M --> W[Durable video jobs]
    W --> F[FFmpeg and FFprobe]
    P --> A[Private versioned storage]
    F --> A
    M --> A
    M -. Payment branch .-> R[Razorpay test gateway]
```

## Boundaries and target

- The modular monolith fits ownership, cross-feature writes, a single delivery build and current operations. Retain it. Worker admission and rendering already split native processing from the servlet boundary. Track isolated worker resource envelopes before considering another process.
- Studio is the cross-domain orchestrator. It depends directly on cards, design resources, storage, ceremony, messaging and video. Microsite depends on the immutable artifact and share/RSVP interfaces. Keep public DTOs separate from source entities. Preserve transaction lock order and immutable approval references as modules evolve.
- Catalog and rendering are coupled in both directions: availability validates rendering, and the preview coordinator invokes catalog and rendering. Resource health should remain centralized, while hot paths consume a compact validated descriptor. IM-A03 is the immediate example. Package-level dependency cycles are not necessarily Spring bean cycles. The exercised contexts start.
- Direct internal imports also show two-way package references between invitation and storage, and between cinematic and rendering. A one-way port is warranted only when an existing change is hard to isolate or test. Start with an explicit boundary for asset authorization and immutable metadata, then measure how many direct dependencies it replaces. The import inventory does not include fully-qualified references and runtime configuration. [Import evidence](../../target/audit-restart/module-imports.log)
- Repositories mix JPA and JDBC appropriately for ownership entities and explicit row locks. Method naming and state ownership need stronger documentation around Studio/worker boundaries, payment reservation and restoration. Facilitating root-cause analysis has higher leverage than replacing repositories or DTOs wholesale.
- Exception shapes are mostly localized through the auth advice, while several controllers and filters write responses directly. Add contract tests and align incidental differences before consolidating. Keep signed webhook raw-byte limits distinct from general JSON handling.
- Primary background entry points are `VideoWorker` lifecycle, generation reconciliation startup, photo purge schedule, and test-branch billing reconciliation. The default production job and shutdown boundaries are single-instance assumptions until a shared volume and failover are exercised. Add an executable release manifest and matched DB/volume restore first.

[Database details](06_DATABASE_AUDIT.md) · [Security boundaries](04_SECURITY_AUDIT.md) · [Production topology](08_PRODUCTION_READINESS.md)
