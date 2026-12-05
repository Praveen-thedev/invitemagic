# InviteMagic Task 4 video rendering implementation report

## Compatibility baseline

Work began on `feat/video-rendering` at `cc1208d`, the Task 3 merge. The supplied Task 4 specification was the only untracked file. The review covered the Task 1–3 reports, Task 2 compiler correction, Flyway V001–V005, Hibernate and MySQL ownership, Task 2 copy-on-write editing, Task 3 fingerprint and renderer, existing invitation-generation fencing and storage, React localization, and the backend workflow. The branch has no hosted remote ref during this local implementation.

The video design keeps the existing static and preview routes. It uses a separate additive schema and managed storage namespace. The worker receives resolved immutable scene inputs and requires a matching packaged template digest. Job admission serializes quotas before beginning the coherent owner and storyboard read. Workers use a separate DB transaction for each lease or state mutation and never hold transactional locks during rendering or encoding.

## API and customer flow

Invitation Detail uses the current storyboard options and revision. An explicit **Render video** action submits an authenticated job. History survives refresh, including after reauthentication. Active rows poll at 2, 5 or 10 seconds and pause background polling. The UI exposes actual phase, attempt, progress and cancellation. It retains one in-memory idempotency key across retries of the same submission and requests a fresh storyboard if the source is stale. Completed videos load through an authenticated blob, with both an advertised and actual byte limit. Seeking starts after the private blob is available. The browser revokes playback URLs on replacement or unmount. Download uses a private attachment endpoint. WhatsApp users can attach the MP4 manually with the existing copied caption.

| Method | Route | Result |
| --- | --- | --- |
| GET | `/api/v1/cinematic/music` | Approved music metadata |
| POST | `/api/v1/invitations/{id}/cinematic/videos` | 202 and Location, with `Idempotency-Key` |
| GET | `/api/v1/invitations/{id}/cinematic/videos?page=0&size=10` | Bounded owner history and renderer availability |
| GET | `/api/v1/invitations/{id}/cinematic/videos/{job}` | Job status and verified asset metadata when complete |
| POST | `/api/v1/invitations/{id}/cinematic/videos/{job}/cancel` | Immediate queued cancellation or cooperative running cancellation |
| GET, HEAD | `/api/v1/invitations/{id}/cinematic/videos/{job}/content` | Private inline MP4 |
| GET, HEAD | `/api/v1/invitations/{id}/cinematic/videos/{job}/download` | Private attachment |

Submission body example

```json
{
  "options": {
    "templateCode": "ROYAL_PALACE_01",
    "templateVersion": 1,
    "locale": "hi",
    "ceremonyIds": [12, 10],
    "includeHashtag": true,
    "messageLanguage": "hi-Latn",
    "closingText": "सादर आमंत्रित"
  },
  "snapshotFingerprint": "<current storyboard fingerprint>",
  "musicCode": "PALACE_DUSK_V1"
}
```

Use a null music code for silence. The API verifies role and invitation ownership before returning jobs or asset bytes. A canonical duplicate returns the same job even after a source edit or renderer outage. A different request using the same key or a new request using a stale fingerprint returns 409. Admission quotas return 429 with Retry-After. A new job requires a ready media toolchain. Existing history and completed files remain accessible while the worker is disabled.

## Persistence and the worker

- V006 adds the admission singleton, immutable snapshots, jobs and completed video metadata with restrictive foreign keys. The composite snapshot foreign key binds it to the same invitation as the job. V001–V005 were preserved. Job and private file IDs are generated UUIDs.
- Admission takes the singleton lock before the first consistent read in `REPEATABLE READ`. It then checks ownership, idempotency and both quotas on the same snapshot. Other writers never take the admission lock and workers do not lock a wedding or invitation during encoding. The persisted plan keeps resolved text and ordered scene metadata, font and SVG digests, the template digest, audio ID and digest, and schema, renderer and profile revisions. JSON properties and map keys have a stable sort order, encoded as UTF-8 and checked with SHA-256. A normalized request hash includes the storyboard fingerprint, normalized options and selected track. Accepted jobs no longer depend on the old HMAC or mutable wedding data. Private captions, notes, addresses and map links are excluded.
- Due and expired rows are selected with `FOR UPDATE SKIP LOCKED`. Each claim increases the fence and assigns a distinct attempt key. Heartbeats run on a separate scheduler. Every progress, completion and failure mutation checks owner lease, fence, state and MySQL UTC expiry. Cancellation wins if its flag is committed before the fenced completion. Terminal completion cannot be cancelled. The default is three attempts with bounded exponential backoff and jitter. Non-reproducible resources, overflow and verifier rejection are permanent failures. Expired leases are requeued or finalized under row locks. The worker stops claiming on shutdown, terminates a local media process and preserves recoverable durable state.
- Phases are Waiting, Preflight, Rendering, Encoding, Verifying, Publishing and Done. Progress is monotonic within an attempt and resets on a new claim. It uses completed scene count and FFmpeg's frame counter, with additional milestones after verification and durable publication.
- Output stays in a unique private attempt directory. The verified file is hashed, forced and moved to a unique key on the same filesystem. Asset metadata and completed status commit together. Known failures clean their own work. Ambiguous outcomes remain for a fenced sweep after a two-hour grace period. Recovery waits for concurrent publication before deciding whether a file has a committed reference. Range and HEAD requests repeat ownership and SHA-256 verification. The server streams in 64 KiB chunks with a four-request video streaming cap. Byte ranges use 206 and invalid or multiple ranges use 416. HTTP responses use private/no-store, nosniff and no-referrer.

## Frame and audio profile

- The video path renders original 1080 × 1920 SVG scenes through Batik and shared text shaping. Preview remains at 576 × 1024 and its existing limits. A process pixel budget covers one HD scene alongside up to two previews. All HD text must fit before the first encode. The work quota is 1 GiB, the output limit is 100 MiB and the timeline limit is 180 seconds by default. There is one worker per process, two encoder threads by default, a 15-minute attempt limit, and a 60-second lease renewed every 15 seconds.
- The 30 fps planner rounds positive scene durations to the nearest frame, with half frames rounded up. A positive transition has at least one frame. Adjacent overlaps must leave a body frame. Segments contain disjoint body frames and pairwise linear crossfades, using integer offsets. Zoom and pan stay within a 3.4 percent crop from original HD images. They preserve the template's text-safe placement. Each segment is encoded once with libx264, the fast preset, CRF 22 and zero B frames. The muxer copies segments into the final stream using cumulative rounded microsecond durations and a 30,000 Hz track timebase. The output uses constant 30 fps, square pixels, yuv420p, limited-range BT.709 and faststart.
- Palace Dusk is an original generated eight-second instrumental loop. It is dedicated under CC0 1.0. The accepted snapshot pins the exact bundled WAV digest. The encoder loops it to the frame-quantized duration, reduces gain, applies a 350 ms fade-in and 600 ms fade-out, and encodes stereo AAC-LC at 48 kHz. Silent jobs contain one video stream and no audio. [Bundled music license](../src/main/resources/cinematic/music/LICENSES.md)
- FFmpeg and FFprobe must be explicitly provisioned. The service checks approved absolute executable paths, matching supported major versions, libx264 and AAC encoders and the required filters. The process builder has no shell, strips inherited app credentials and passes only generated local names and enum-derived filter values. Local file and pipe protocols are allowlisted, both pipes are drained, output inspection is bounded, and the worker terminates timed-out or cancelled process trees. FFprobe validates profile, frame counts, size and duration, and the verifier checks MP4 top-level boxes for faststart. Production checks structure and stream metadata before publish. Acceptance runs also decode every frame and audio packet with FFmpeg.

## Verification and artifacts

| Check | Result |
| --- | --- |
| Guarded Maven verify and MySQL 8.4.11 | Passed. 159 tests discovered, 157 passed, two skipped, zero failures or errors. The suite included fresh and populated V005 upgrades, admission races, fencing and rollback, cancellation, orphan cleanup, real encoding and full decode, plus restore of private video metadata and test transport bytes. |
| Real Windows FFmpeg sample generation | Passed with 9.1 Essentials from Gyan, two encoder threads. Both 22.900-second samples decoded completely. Each had 687 frames. English had no audio. Hindi had one 48 kHz stereo AAC-LC stream. |
| Browser and restart | Passed. Four Chromium tests used Vite with the real packaged backend and two used the Spring-hosted bundle. Playback decoded to 1080 × 1920 in Chromium, the download completed, a second job cancelled, and a stopped worker's job completed on attempt two after the backend restarted. |
| Frontend lint, unit suite, TypeScript/Vite and backend bundle | 42 Vitest tests passed across six files. Lint and both builds passed. |
| Linux CI and container | Bash syntax and local Java checks ran. Docker, WSL Linux execution and a hosted run for unpushed changes remain pending. The workflow provisions FFmpeg, requires the real encoder checks and preserves command diagnostics alongside sanitized JUnit results. The container smoke checks the worker's separate video health endpoint. |
| Previous release on V006 | The separately built `cc1208d` jar started on a fresh V006 fixture. Its synthetic invitation, schedule, saved text, public share and PNG/PDF hashes passed the packaged restart checks. This verifies those compatibility paths only. |

The existing Windows tests `ReliableGenerationTests.symlinkedOutputCannotBePublished` and `LocalAssetStoreTests.symlinkEscapeIsRejected` skipped because the host disallows unprivileged symlinks. Both required real encoder tests ran. The Git Bash Java 25 test compile and dependency classpath check passed. A final full-run media pass independently re-encoded the same samples in 42.127 seconds for English and 41.196 seconds for Hindi.

| Synthetic sample | File bytes | Work directory bytes before cleanup | Encode and verify wall time |
| --- | ---: | ---: | ---: |
| English silent | 4,983,949 | 11,479,827 | 56.936 s |
| Hindi with Palace Dusk | 5,079,040 | 12,758,356 | 48.831 s |

Windows test machine was an Intel Core Ultra 7 356H with 16 logical processors. A 200 ms process sampler during the separate packaged browser run observed 21 media processes, a maximum individual working set of 297,693,184 bytes and 36.1875 sampled cumulative CPU seconds. The sample can miss short-lived processes and is a lower bound on CPU, rather than an aggregate JVM memory or peak disk measurement. No latency or capacity SLA follows from these synthetic tests.

The storyboard estimate for both fixtures was 22.950 seconds. Frame quantization reduced the measured output to 22.900 seconds. The test wrote both `nb_read_frames` and audio metadata to the FFprobe JSON and checked the decoded video frame count.

- Playable files are `target/video-samples/royal-palace-en.mp4` and `target/video-samples/royal-palace-hi.mp4`.
- Verification output is `target/video-samples/royal-palace-en-ffprobe.json` and `target/video-samples/royal-palace-hi-ffprobe.json`.
- The sheet below shows frame 0, just before and during the opening transition, the couple reveal, a middle ceremony frame and the last frame. I inspected both scripts and the transition for alignment, text margins and legibility.

![Extracted English and Hindi video contact sheet](samples/royal-palace-video-contact-sheet.png)

### Reproduction

Use tested Java 25 and explicitly provisioned FFmpeg and FFprobe. The Windows Gyan Essentials 9.1 archive matched the published SHA-256 `835b9a733445ba7a56a37a26cf7bde84e2f3ce7da2a8ec984276bb2abb1b922c`. The actual binaries and artifact outputs remain under ignored `target/`. Gyan's build enables GPL and libx264. The Ubuntu image obtains its package from the base distribution's archive, with an optional build-time version pin. Confirm the approved package and redistribution obligations before releasing an image. [FFmpeg downloads](https://ffmpeg.org/download.html) [Gyan releases](https://www.gyan.dev/ffmpeg/builds/) [FFmpeg licensing](https://ffmpeg.org/legal.html)

```powershell
$binaries=Get-Content target/video-tools/paths.json -Raw | ConvertFrom-Json
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG=$binaries.ffmpeg
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE=$binaries.ffprobe
.\mvnw.cmd -o -B -ntp '-Dtest=VideoRealEncoderTests' '-Dvideo.requireEncoder=true' '-Dvideo.sample.dir=target/video-samples' test
npm.cmd --prefix frontend ci --no-audit --no-fund
npm.cmd --prefix frontend run lint
npm.cmd --prefix frontend test
npm.cmd --prefix frontend run build
npm.cmd --prefix frontend run build:backend
```

The guarded full run used a fresh workspace copy under `target`, then the existing `BootstrapTestDatabase` guard and Maven `verify -Dvideo.requireEncoder=true`. The local harness is `target/video-verify.ps1` and the output is `target/video-verify.log`. The packaged browser harness is `target/video-browser-final.ps1` with logs under `target/video-browser-*/`. It uses a disposable MySQL database, fresh private storage, synthetic credentials, actual FFmpeg, `npm run test:e2e` and the separate Playwright production config. `frontend/e2e/video-restart.cjs` drives the worker restart portion. To run the hosted-equivalent Linux toolchain and Docker workflow from a fresh Linux checkout with Docker, use `bash scripts/ci/backend.sh`.

Extract the contact sheet using the two generated MP4s and the source frame indexes 0, 102, 111, 120, 343 and 686. Select those frames with FFmpeg's `select` filter, scale each to 200 × 356, tile one row per locale and join the rows with `vstack`. No private customer content is included.

## Changed files and remaining release conditions

- Schema and storage. `V006__cinematic_video_rendering.sql`, `VideoDisk`, `VideoContent`, Flyway migration coverage and extended storage restore coverage.
- Video backend. The new `Video*`, `FfmpegCommands` and `MediaProcessRunner` classes in `src/main/java/com/invitemagic/cinematic/`. The existing renderer shares the bounded HD shaping path and the cinematic request advice covers video submissions. The authentication and response classes apply owner-role, rate and Problem Details conventions.
- React and assets. `VideoRenderPanel.tsx`, the cinematic preview, API types and client, labels, styles, generated Spring bundle, the two React test files and packaged and development browser tests. The approved WAV and its CC0 notice live under `src/main/resources/cinematic/music/`.
- Operations. `Dockerfile`, `docker/healthcheck.sh`, `.env.example`, backend Actions workflow and script, deployment and Flyway runbooks, this report and the extracted contact sheet.
- Acceptance tests. `VideoEngineTests`, `VideoDurabilityTests`, `VideoRealEncoderTests` and `frontend/e2e/video-restart.cjs`. Real media acceptance is required in CI and explicitly skipped by a developer test run without provided tools.

Quiesce or drain before rolling back or replacing a pinned renderer. Keep V006 and verified files available during rollback. Restore with workers off and expire recovered RUNNING leases before turning workers back on. The completed-file and snapshot retention policy is described in the deployment runbook. The API does not yet expose an owner deletion or explicit retry endpoint. The short sample profile has no measured maximum-duration encode or long-running cluster load test. System-level isolation, the Linux package version, the Docker smoke and actual mobile device playback remain release checks.

No commit, push or deployment was made. The working tree remains on `feat/video-rendering`.
