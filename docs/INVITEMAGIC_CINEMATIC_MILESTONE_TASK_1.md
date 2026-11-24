# InviteMagic — Cinematic Invitations
## Milestone specification for Codex | Task 1: Messaging and wedding hashtags

Status: proposed implementation; not yet applied to the repository.
Target branch: `feat/invitation-messaging`

## 1. Product objective
Extend InviteMagic from static wedding cards (PNG/PDF) toward a personalized invitation studio supporting captions, wedding hashtags, multi-ceremony invitations and cinematic MP4 output. Task 1 delivers messaging independently of rendering. The reference is a vertical, approximately 58-second royal wedding invitation accompanied by a romantic WhatsApp message. Its personalized couple branding, family closing and distinct ceremony scenes motivate later tasks; do not copy its artwork, music or personal data into production templates.

## 2. Repository inspection (mandatory before edits)
You are a senior Java/Spring Boot engineer working in the existing InviteMagic repository. Inspect `git status --short --branch`, current build files, package structure, migration history, invitation/customer/event/template entities, services, controllers, DTOs, error handling, security, storage, localization, tests and CI. Read project instructions and documentation. Identify actual versions and conventions; do not upgrade dependencies merely for this task. Report the implementation plan and affected files before editing. Do not discard uncommitted work, reset, force push, commit or merge without explicit instruction. If Hindi localization is on an unmerged branch, coordinate the dependency rather than duplicating localization or silently basing work on stale main.

## 3. Scope and non-goals
Deliver editable invitation captions in English, Hindi and Hinglish; deterministic hashtag suggestions; persistence; validation; authenticated/authorized access consistent with existing security; copy/share-ready output; tests and documentation. Preserve static invitation creation, template selection, rendering, existing API contracts and storage behavior. No FFmpeg, video generation, AI provider, automatic WhatsApp sending, frontend framework migration, payment or RSVP implementation in Task 1. If no frontend exists, implement API and documented examples only. Do not claim an API-only implementation has a working copy button.

## 4. User stories and rules
- As a customer, I can request a caption based on an existing invitation, its couple names and available event details, with a selectable tone and language.
- I can request hashtag suggestions, select one or enter my own, and edit the caption before saving.
- I can retrieve the saved message and copy it into WhatsApp alongside my existing card.
- Changing a message never triggers rendering or modifies an existing image/PDF.
- Generated text must not invent relationship history, family names, dates, venue or RSVP details. Optional user-supplied story text may be used as provided, with limits. Omit unavailable optional details cleanly.
- Hashtags are suggestions, not proof of uniqueness or ownership. No claims of Instagram availability.

## 5. Domain and persistence
Proposed table `invitation_messages`: id (follow existing ID convention), invitation_id (FK, non-null), language, tone, caption (text), hashtag (nullable), created_at, updated_at, version (optimistic locking where appropriate). One editable message per invitation per language; unique constraint on (invitation_id, language). Index only as needed; the unique constraint already supports invitation_id lookups. Follow existing deletion/lifecycle policy; do not add destructive cascades without review. Persist final user-approved text, not transient suggestions. Existing rows must work without message records. Use a new Flyway migration at the next available version; never modify applied migrations. Test on PostgreSQL using existing integration-test infrastructure. Use DTOs, not JPA entity serialization.

Language codes: `en`, `hi`, `hi-Latn` (Hinglish). Tones: `ROMANTIC`, `ROYAL`, `TRADITIONAL`, `SIMPLE`. Reuse project localization infrastructure and map public codes consistently; if a different existing convention is used, document the mapping. Use UTF-8 throughout. Store enum values as strings or validated equivalent. Avoid hardcoded database-specific limits unless justified. Suggested defaults: caption 3000 Unicode code points, hashtag 80 code points excluding #, optional story 500 code points. Validate after normalization and trimming; reject empty captions, control characters except legitimate line breaks, and unsupported enums. Preserve Hindi combining marks and emoji sequences; count code points rather than UTF-16 units. Normalize hashtags to NFC, accept Unicode letters, marks, digits and underscore, require at least one letter or digit, prohibit whitespace, multiple # prefixes and punctuation. Store a single canonical leading # (or store without # consistently and document it). Never silently truncate a name.

## 6. API contract (adapt URI prefix to repository conventions)
| Method | Proposed path | Behavior |
|---|---|---|
| POST | /api/invitations/{id}/messages/preview | Generate caption and suggestions without persistence |
| PUT | /api/invitations/{id}/messages/{language} | Create/update approved caption and optional hashtag |
| GET | /api/invitations/{id}/messages/{language} | Retrieve saved message |
| POST | /api/invitations/{id}/hashtags/suggestions | Generate bounded deterministic candidates |

Preview body example: `{"language":"en","tone":"ROMANTIC","includeEmojis":true,"hashtag":"#RahulWedsPriya"}`. Preview returns `caption`, `hashtagSuggestions`, `language`, `tone`. Save body example: `{"tone":"ROMANTIC","caption":"Join us as Rahul and Priya begin a new chapter.","hashtag":"#RahulWedsPriya"}`. Use route language as source of truth. Return saved DTO with ID, language, tone, caption, hashtag, timestamps and version if used. Match existing success/error envelope. Return 400 for invalid input, 404 for unavailable invitation/message, 409 for optimistic concurrency conflicts if applicable. Apply ownership checks to every route, not just save. If no ownership/authentication mechanism exists, do not expose these endpoints publicly as production-ready: document the blocker and use existing restricted development conventions until authorization is implemented. Never authorize access solely by invitation ID. Do not introduce an incompatible global security configuration.

## 7. Implementation design
Suggested package `com.invitemagic.messaging` (adapt to existing structure): `InvitationMessage`, `InvitationMessageRepository`, `InvitationMessageService`, `InvitationMessageController`, DTOs, `CaptionGenerator`, `HashtagGenerator`, `MessageLanguage`, `MessageTone`. Keep generators pure and testable. Service loads the invitation and authoritative event/couple data in a transaction; no lazy entity access outside required scope. Read-only transactions for retrieval/preview where useful; write transaction for save. Handle uniqueness conflicts deterministically and do not silently overwrite concurrent updates. Keep rendering services untouched unless a minimal compatibility change is necessary.

Caption generation: localized templates per tone with named placeholders or existing safe formatting utility. Use date formatting in requested language and known event timezone; date-only values must not shift across timezones. Do not infer timezone from city. If existing date representation lacks timezone, preserve its local semantics. Hindi example: `स्नेह और आशीर्वाद के साथ, राहुल और प्रिया के विवाह समारोह में आपका हार्दिक स्वागत है।` Hinglish example: `Rahul aur Priya ki shaadi mein aapka dil se swagat hai!` Use actual supplied names; do not automatically transliterate or translate proper names. When emoji option is off, omit template-added emoji. Keep templates original and externalized according to existing i18n conventions. Escape only at output boundaries (e.g. HTML UI), not when storing plain text.

Hashtag algorithm: normalize input names, retain safe letters/marks/digits, build candidates using full names, initials, simple localized suffixes (Weds, Forever, KiShaadi, विवाह where appropriate). Return up to 8 unique nonempty candidates in stable order; fewer if insufficient valid data. Do not generate empty or misleading candidates. Support custom Unicode hashtags and manual edits; do not require English transliteration. Examples for fictional names: #RahulWedsPriya, #RPKiShaadi, #RahulPriyaForever. Do not call external AI services in this phase.

Sharing: expose plain caption and optional hashtag; append hashtag once when constructing share text. If frontend exists, provide copy action and WhatsApp click-to-chat URL `https://wa.me/?text=<UTF-8 percent-encoded text>`. Encode once; verify spaces, newlines, #, Hindi and emojis. WhatsApp link shares text, not a locally generated attachment. Users must attach PNG/PDF/MP4 manually or use supported OS share capabilities later. Do not expose private storage paths or add public links without explicit access controls. Avoid logging message bodies, names, phone numbers or share URLs with PII.

## 8. Tests and acceptance criteria
- Unit tests: stable hashtag output, duplicate candidates, punctuation, whitespace, Hindi combining marks, emoji-only input, invalid custom tags, long names, caption fallback, all 12 language/tone combinations, emoji toggle, missing optional fields, no invented data.
- Service tests: correct authoritative invitation fields, preview creates no rows, save and update, retrieval, per-language isolation, missing invitation, ownership checks, concurrency/uniqueness handling.
- Controller tests: request validation, invalid language/tone, expected HTTP statuses, authorization, response structure; UTF-8 encoding and share text round trip.
- Migration tests: fresh schema and upgrade from previous schema with existing invitation records; FK and unique constraints.
- Regression: all existing static rendering, Hindi localization, template/catalog, storage and API tests pass. Run repository wrapper and CI-equivalent checks (`.\mvnw.cmd clean verify` on Windows or `./mvnw clean verify` on Unix if Maven wrapper is present; otherwise use actual build tooling). Do not claim tests passed unless executed; report failures and blockers separately.
- Acceptance: create existing static invitation, preview caption, save custom hashtag/caption, retrieve saved message after restart, verify original PNG/PDF unaffected. No new rendering process or network dependency required.

## 9. Future tasks (design context only; do not implement now)
| Task | Branch | Deliverable |
|---|---|---|
| 2 | feat/multi-event-invitations | Wedding aggregate with ordered ceremonies, date/time/venue per ceremony; backward-compatible migration of existing event model |
| 3 | feat/cinematic-templates | Versioned declarative scene definitions, asset manifest, duration, layer positioning, text slots, transitions; preview thumbnails; locale and aspect ratio support |
| 4 | feat/video-rendering | Bounded asynchronous render jobs, frame rendering, FFmpeg composition, licensed audio, H.264/AAC MP4, durable storage and retries |
| 5 | feat/invitation-studio | Template selection, editable scenes/branding, preview, progress, download, sharing; web invitation/RSVP later |

Video reference-inspired scene plan (illustrative original template, not a faithful copy): palace opening 0–7 s; couple monogram/name/hashtag 7–15 s; wedding announcement 15–25 s; pre-wedding ceremonies 25–40 s; wedding schedule and venue 40–53 s; family closing 53–58 s. Timing is proposed, not measured. Use 1080×1920 target, 30 fps as initial configurable output profile; consider smaller preview output. Video jobs should use immutable snapshots of event data/template versions, bounded concurrency, timeouts, idempotency, cancellation and cleanup. Do not run FFmpeg directly in a request thread; use ProcessBuilder argument lists, trusted asset paths, resource limits and no arbitrary user-supplied command flags. Start with existing Java modular monolith and database-backed job queue; no Kafka or microservices required initially. Reuse SVG/Batik where suitable; verify complex-script shaping against existing Hindi renderer. Licensing and user consent are required for assets, music and photographs. Actual design/animation engine choice remains open until Task 3.

## 10. Codex completion report
Create `docs/INVITEMAGIC_INVITATION_MESSAGING_REPORT.md` with summary, actual files changed, migration and schema, API examples, design decisions, tests executed and results, security constraints, compatibility notes, known limitations and follow-up tasks. Show `git diff --check` and `git status --short --branch`. Stop after implementation and report; do not automatically commit/push. Explicitly call out deviations from this spec. Keep changes confined to Task 1.
