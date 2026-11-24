# InviteMagic Task 1 — Invitation messaging and wedding hashtags

## Repository and implementation

The starting branch was `feat/invitation-messaging` at `7f2307c`. PR #10 had already merged English and Hindi localization. The supplied specification was present as an untracked file and was preserved. The repository uses Java 25, Spring Boot 4.1.2, Spring Data JPA, MySQL 8.4, Flyway, React, Vite and npm. Maven and CI already share a disposable MySQL test harness.

The private Invitation Detail screen now offers English, Hindi and Hinglish captions with romantic, royal, traditional and simple tones. A user can generate a preview with an optional personal note and emoji, pick a suggested hashtag or type one, edit the caption and save. Copy and WhatsApp use the saved text. WhatsApp opens a text-only link after a click. The customer can download and attach the existing PNG/PDF separately.

The language and tone choose an original template from the existing message bundles. Requests use actual event names, date and venue data from the owned invitation. Missing optional details are omitted and the date stays a `LocalDate`. Hinglish uses `hi-Latn` for caption text. The existing app language switch continues to use `en` and `hi` for controls and API errors. Message language is independent of card and app language. Proper names stay in their supplied scripts.

Text is normalized to NFC, trimmed and validated by Unicode code point. Captions allow 1–3,000 code points and preview notes allow up to 500. Line breaks are normalized to LF. Unsupported controls are rejected and Hindi joiners and emoji sequences are preserved. Hashtags accept letters, marks, decimal digits and underscores, require at least one letter or digit, and allow at most 80 code points before the canonical `#`. Suggestions use full names and whole grapheme initials in stable order, with up to six candidates, within the eight-candidate limit. Overlong candidates are skipped. Hashtag availability or ownership is never asserted.

## Migration and storage

`V004__invitation_messages.sql` creates a UTF-8 table with a numeric ID, invitation FK, language, tone, caption, optional hashtag, creation/update timestamps, and optimistic-lock version. The language/tone checks and unique `(invitation_id, language)` constraint enforce the supported values and one record per language. The FK uses restrictive deletion behavior. There is no automatic backfill. V001–V003 stay byte-for-byte unchanged and existing invitation assets and share links retain their references.

Writes lock the owned parent row for the short save transaction, including when no message exists yet. Creation omits the version or passes null. Updating requires the version returned by GET or the last successful PUT. Stale versions, concurrent first saves and lock contention return 409. A matching no-op PUT leaves the version unchanged. Preview and suggestions are read-only. The restore test copies the new table with other invitation metadata. Rollout and adoption instructions identify V004 as the next approved migration.

## Authenticated API

All paths below use the existing `/api/v1/invitations/{id}` prefix and a Bearer access token for the invitation owner. Validation uses the existing Problem Detail response. Unauthenticated requests receive 401. A missing or unowned invitation and a missing message receive 404. Invalid inputs receive 400 and save conflicts receive 409. Both creation and update return 200 with the full saved DTO.

| Method and suffix | Example body or result |
| --- | --- |
| `POST /messages/preview` | `{"language":"hi-Latn","tone":"ROMANTIC","includeEmojis":true,"story":"Come celebrate with us.","hashtag":"#RahulWedsPriya"}` returns `caption`, `hashtagSuggestions`, `language`, `tone` and the normalized optional `hashtag`. |
| `POST /hashtags/suggestions` | `{"language":"hi"}` returns `{"hashtagSuggestions":["#राहुलसंगप्रिया", ...]}` for the applicable names. |
| `PUT /messages/hi-Latn` | Create with `{"tone":"SIMPLE","caption":"Rahul aur Priya ki shaadi mein aaiye!","hashtag":"RahulWedsPriya"}`. Include `"version":0` for the first edit of that message. Set `"hashtag":null` to remove it. |
| `GET /messages/hi-Latn` | Returns `id`, `language`, `tone`, `caption`, `hashtag`, `shareText`, `createdAt`, `updatedAt` and `version`. |

`shareText` preserves the approved caption and appends the selected hashtag on its own line when the caption does not already contain that whole hashtag. The browser percent-encodes the text once for `https://wa.me/?text=...`. Copy and share exclude card files, private storage locations and playback links. The existing customer role, real account ownership resolution, private/no-store headers and Problem Detail handling apply. The module does not log captions, names, phone numbers or outgoing share URLs. Message text is stored as plain text and rendered through React text and form values.

## Changed files

| Area | Files |
| --- | --- |
| Messaging API and domain | All ten files in `src/main/java/com/invitemagic/messaging/`: `CaptionGenerator.java`, `HashtagGenerator.java`, `InvitationMessage.java`, `InvitationMessageController.java`, `InvitationMessageDtos.java`, `InvitationMessageRepository.java`, `InvitationMessageService.java`, `MessageLanguage.java`, `MessageText.java`, `MessageTone.java`. |
| Schema and localization | `src/main/resources/db/migration/V004__invitation_messages.sql` and `src/main/resources/messages{,_hi,_hi_Latn}.properties`. |
| Frontend | `frontend/src/features/messaging/InvitationMessaging.tsx`, `frontend/src/features/invitations/InvitationPages.tsx`, `frontend/src/api/client.ts`, `frontend/src/types/api.ts`, `frontend/src/components/UI.tsx`, `frontend/src/i18n/messages.ts` and the rebuilt `src/main/resources/static/app.js`. |
| Compatibility | `src/main/java/com/invitemagic/rendering/ShapedCardText.java` uses the actual bundled font filename. The starting branch referenced `fonts/-Regular.ttf`, which prevented mixed-script/Hindi card generation during acceptance. |
| Tests | `MessageGenerationTests.java`, `InvitationMessageTests.java`, `FlywayMigrationTests.java`, `StorageRestoreTests.java`, `InvitationMessaging.test.tsx` and `frontend/e2e/real-backend.spec.ts`. |
| Operator and implementation docs | `docs/FLYWAY_ADOPTION_RUNBOOK.md`, `docs/INVITEMAGIC_DEPLOYMENT_RUNBOOK.md` and this report. |

## Verification

| Check | Observed result |
| --- | --- |
| Isolated Maven wrapper clean, fixture provisioning and full verify | Passed. 126 tests ran, 124 passed, 0 failed and 2 were skipped by the existing Windows symbolic-link permission checks (`ReliableGenerationTests.symlinkedOutputCannotBePublished` and `LocalAssetStoreTests.symlinkEscapeIsRejected`). See `target/messaging-verify.log`. |
| Fresh Flyway install and V003 upgrade | Passed. The upgrade retained the existing Hindi invitation, PNG/PDF references and empty initial message table. FK, uniqueness, valid enum and no-cascade behavior were exercised. |
| Generator, service and HTTP regression | Passed. Four generator tests covered all 12 combinations, Unicode, emoji and bounds. Three integration tests covered authenticated ownership, localized validation, transient previews, versioned saves, concurrent first saves/edits, language isolation and unchanged PNG/PDF bytes. |
| Frontend npm lint, Vitest and TypeScript/Vite production build | Passed with 31 Vitest tests. The lockfile install was exercised in the isolated browser workspace and `npm run build:backend` published the updated Spring-served bundle. |
| Real browser use and Spring-served UI | Passed. Two Chromium real-backend flows and one Spring-hosted flow passed, including actual preview and persistence from the editor and decoding the WhatsApp text URL. Clipboard behavior was verified in Vitest. |
| Restart acceptance | Passed. A new packaged JVM retrieved the approved Hinglish message for a synthetic static invitation. PNG and PDF SHA-256 hashes matched before save, after save and after restart. |
| Production DB or delivery to WhatsApp | Not run. The test used new disposable loopback MySQL 8.4.11 schemas and private fixture storage. The WhatsApp query was decoded and verified locally. |
| Hosted CI and Docker | Not run locally. |

The specification names PostgreSQL. This branch contains a MySQL schema, Hibernate dialect, Flyway MySQL support and a MySQL 8.4 CI harness. Migration and integration testing used that actual engine. No PostgreSQL compatibility is claimed. Maven clean ran first in a new test workspace, followed by guarded DB provisioning and full `verify` commands. That sequence keeps the active data directory and pre-existing working build artifacts out of the clean step.

The font path fix is the only renderer change. Generation, artifacts and sharing authorization continue through their existing paths. No new dependencies or external messaging providers were added. Multi-ceremony, scene definition, video rendering and studio work remain later tasks.

## Git verification

`git diff --check` passed.

```text
## feat/invitation-messaging
 M docs/FLYWAY_ADOPTION_RUNBOOK.md
 M docs/INVITEMAGIC_DEPLOYMENT_RUNBOOK.md
 M frontend/e2e/real-backend.spec.ts
 M frontend/src/api/client.ts
 M frontend/src/components/UI.tsx
 M frontend/src/features/invitations/InvitationPages.tsx
 M frontend/src/i18n/messages.ts
 M frontend/src/types/api.ts
 M src/main/java/com/invitemagic/rendering/ShapedCardText.java
 M src/main/resources/messages.properties
 M src/main/resources/messages_hi.properties
 M src/main/resources/static/app.js
 M src/test/java/com/invitemagic/database/FlywayMigrationTests.java
 M src/test/java/com/invitemagic/storage/StorageRestoreTests.java
?? docs/INVITEMAGIC_CINEMATIC_MILESTONE_TASK_1.md
?? docs/INVITEMAGIC_INVITATION_MESSAGING_REPORT.md
?? frontend/src/features/messaging/
?? src/main/java/com/invitemagic/messaging/
?? src/main/resources/db/migration/V004__invitation_messages.sql
?? src/main/resources/messages_hi_Latn.properties
?? src/test/java/com/invitemagic/messaging/
```
