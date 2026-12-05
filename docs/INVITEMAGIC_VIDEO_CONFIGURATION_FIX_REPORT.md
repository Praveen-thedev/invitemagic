# InviteMagic cinematic video configuration fix

## Root cause

The Windows backend was started with no video settings. Spring Boot bound `app.video.enabled` to its default `false` and left `app.video.ffmpeg` and `app.video.ffprobe` blank. With video disabled, `VideoTools` skipped its probes and the worker stayed stopped. The invitation video history reported the renderer as unavailable. PowerShell could resolve both commands through PATH, but the backend requires explicitly configured absolute paths.

A fresh Maven startup with those three environment variables unset reproduced “Video rendering is temporarily unavailable” on a synthetic invitation. The page hid **Render video** and the startup log had no video probe events. Starting the same code with the launcher emitted `event=video_tools_ready major=9`. The existing Java checks accepted both 9.1 executables, the required `libx264` and `aac` encoders, and all eight required filters. The video health endpoint returned `UP` with the fixture's `storage-production` profile.

## Changed files

| File | Change |
| --- | --- |
| [`scripts/dev/start-video.ps1`](../scripts/dev/start-video.ps1) | Windows launcher resolves the executables, checks the listener ports and starts the Maven wrapper with process-local video configuration. It restores the working directory and previous video environment values and returns Maven's exit code. |
| `docs/INVITEMAGIC_VIDEO_CONFIGURATION_FIX_REPORT.md` | Startup, verification and rollback instructions with the measured results. |

The implementation uses the existing Spring configuration binding and Java renderer. The shared defaults remain disabled with blank executable paths. The existing executable validation, authentication, storage and database configuration, Flyway migrations, rendering limits, and CI checks remain in place. The generated media and verification harnesses are local artifacts under Git-ignored `target/`.

## Start InviteMagic with video on Windows

In an IntelliJ PowerShell terminal, use the repository root and a regular Windows account. The application still uses your usual local settings, including the optional `.invitemagic-local.properties`, database credentials and active profiles. Stop your previous InviteMagic run before starting this one.

```powershell
Set-Location 'D:\Projects\invitemagic'
.\scripts\dev\start-video.ps1
```

From a different working directory, run the script by absolute path with PowerShell's call operator. The launcher always runs Maven from the repository root. For tools installed outside PATH, provide both full executable paths. Either option can also be supplied on its own.

```powershell
& 'D:\Projects\invitemagic\scripts\dev\start-video.ps1' `
    -FfmpegPath 'C:\path to FFmpeg\bin\ffmpeg.exe' `
    -FfprobePath 'C:\path to FFmpeg\bin\ffprobe.exe'
```

The launcher checks the default HTTP port 8080 or `SERVER_PORT`. It also checks `MANAGEMENT_SERVER_PORT` when set, or the default management port 8081 when `SPRING_PROFILES_ACTIVE` includes `storage-production`. Set the port environment variables before running the launcher if you use different local ports. Spring Boot applies its normal property precedence and enforces the actual port bind at startup.

| Environment variable | Spring property | Launcher value |
| --- | --- | --- |
| `APP_VIDEO_ENABLED` | `app.video.enabled` | `true` |
| `APP_VIDEO_FFMPEG` | `app.video.ffmpeg` | Absolute path to `ffmpeg.exe` |
| `APP_VIDEO_FFPROBE` | `app.video.ffprobe` | Absolute path to `ffprobe.exe` |

Look for `event=video_tools_ready major=9` in the startup log. Open the app on its configured HTTP port, sign in, open an owned invitation, and choose **Generate storyboard** in **Cinematic preview**. Choose a music option, then select **Render video**. When the job shows **Completed**, select **Load video for playback** or **Download MP4**.

### Manual fallback and IntelliJ Run

If PowerShell policy restricts script execution, run these commands in the same terminal.

```powershell
Set-Location 'D:\Projects\invitemagic'
$ffmpeg = (Get-Command ffmpeg.exe -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
$ffprobe = (Get-Command ffprobe.exe -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
$env:APP_VIDEO_ENABLED = 'true'
$env:APP_VIDEO_FFMPEG = $ffmpeg
$env:APP_VIDEO_FFPROBE = $ffprobe
Get-ChildItem Env:APP_VIDEO_*
.\mvnw.cmd spring-boot:run
```

The current WinGet installation resolved both executable names under `%LOCALAPPDATA%\Microsoft\WinGet\Packages\Gyan.FFmpeg_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-9.1-full_build\bin`. The commands above show the full paths for this shell and also work after a WinGet update.

For the IDE Run button, use **Run > Edit Configurations > Spring Boot > Environment variables**. Set the three variables from the table using the full paths shown by PowerShell. Use the repository root as the working directory so the local configuration import resolves as usual. Keep the Run Configuration local. A separate IntelliJ Run process does not inherit changes made in its terminal.

On this checkout, the three equivalent `app.video.*` properties were added to the Git-ignored `.invitemagic-local.properties` after the running IntelliJ instance was found to have no video settings. IntelliJ picks up these local settings on its next start from the repository root. Existing processes need a restart. On the invitation detail page, **Download MP4** is in **Cinematic preview → Video jobs** for a completed render. Generating a storyboard prepares the preview, then **Render video** creates the MP4.

A fresh plain Maven startup with the local properties and no `APP_VIDEO_*` environment variables logged `event=video_tools_ready major=9`. Chromium completed a second render on the disposable fixture, displayed **Download MP4**, and saved a file with the same SHA-256 as the sample below. [Local configuration acceptance log](../target/video-configuration-fix/local-config-acceptance.log)

## Verified video

The test used a fresh guarded MySQL 8.4 instance at loopback port 13325 with separate storage under `target/` and the existing Flyway bootstrap. Spring Boot served the existing UI on `http://127.0.0.1:18080` with the management endpoint at `http://127.0.0.1:18081/actuator/health/video`. The app rendered a Hindi `ROYAL_PALACE_01` version 1 storyboard with the synthetic wedding of Priya and Rahul in Delhi on 15 February 2099, two additional ceremonies and the `PALACE_DUSK_V1` music option.

| Check | Result |
| --- | --- |
| Render and playback | HTTP 202, then **Completed** in 36.209 seconds as observed by the browser. Headless Chromium played the protected video and saved the browser download. |
| Browser sample | [`target/video-configuration-fix/invitemagic-video.mp4`](../target/video-configuration-fix/invitemagic-video.mp4), 5,734,731 bytes |
| Video stream | H.264 High, level 4.0, 1080 × 1920, 30 fps, 825 decoded frames, 27.500 seconds, yuv420p, BT.709 |
| Audio stream | AAC-LC, stereo, 48 kHz, 27.500 seconds |
| Independent inspection | [FFprobe JSON](../target/video-configuration-fix/invitemagic-video-ffprobe.json) and full FFmpeg decode of both streams with exit code 0. |
| Access control | Anonymous content request returned HTTP 401. The signed-in owner received HTTP 206 with the requested 12 bytes. |
| Existing invitation functions | Browser PNG and PDF downloads had the expected file signatures. The authenticated fixture read back the saved message, schedule and share and matched the pre-render PNG/PDF hashes. |

Sample SHA-256 `E9418C44B05AA10E2D288A381BDD1382A1D690B0776462BE9CE7788C18DFA91A`.

Run these media checks from the repository root.

```powershell
$sample = 'target/video-configuration-fix/invitemagic-video.mp4'
ffprobe.exe -v error -count_frames -show_streams -show_format -of json $sample
ffmpeg.exe -v error -xerror -nostdin -threads 2 -i $sample -map '0:v:0' -map '0:a:0' -f null -
Get-FileHash -Algorithm SHA256 -LiteralPath $sample
```

## Tests

The following commands ran from the repository root in regular Windows PowerShell. The test commands that invoke local scripts used `RemoteSigned` for the child PowerShell process because this host's default policy blocked direct script execution.

```powershell
$env:INVITEMAGIC_VIDEO_TEST_FFMPEG = (Get-Command ffmpeg.exe -CommandType Application | Select-Object -First 1).Source
$env:INVITEMAGIC_VIDEO_TEST_FFPROBE = (Get-Command ffprobe.exe -CommandType Application | Select-Object -First 1).Source
.\mvnw.cmd -o -B -ntp '-Dtest=VideoEngineTests,VideoRealEncoderTests' '-Dvideo.requireEncoder=true' '-Dvideo.sample.dir=target/video-configuration-fix/encoder-samples' '-Dmdep.outputFile=target/video-configuration-fix-classpath.txt' test dependency:build-classpath
npm.cmd --prefix frontend test -- src/features/cinematic/CinematicPreview.test.tsx src/features/cinematic/VideoRenderPanel.test.tsx
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\video-configuration-fix\launcher-checks.ps1
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\target\video-configuration-fix\verify.ps1
```

| Test | Result |
| --- | --- |
| Maven engine and real encoder | 6 passed, 0 failed, 0 skipped. The real encoder also produced and fully decoded two 22.900-second samples under `target/video-configuration-fix/encoder-samples/`, one English without music and one Hindi with music. |
| Vitest cinematic preview and video panel | 6 passed, 0 failed, 0 skipped. |
| Launcher checks | 9 passed, 0 failed, 0 skipped. Covered the PowerShell parser, PATH and explicit paths, spaces in paths, invocation from a different directory, native exit status, environment and working-directory restoration, missing or invalid binaries, and occupied application and management ports. |
| Windows application acceptance | 11 checks passed on the disposable instance, covering default UI, launcher startup and readiness, authenticated Chromium render/playback/download, access control, PNG/PDF, messaging and full media decode. [Acceptance log](../target/video-configuration-fix/acceptance.log) |

## Verification limits and rollback

- The browser run used disposable data. A read-only metadata probe against the existing local schema found all four V006 video tables. The first direct JDBC connection returned SQLSTATE `08001`. A TLS metadata check and the subsequent retry with the default URL both succeeded. Local database settings and data were left alone.
- An existing developer database needs the video schema from V006 and writable private storage. The launcher uses the application's existing database and migration policy. It does not apply migrations.
- The port preflight covers the launcher settings documented above. With listener overrides from sources such as JVM flags, external config or `SPRING_APPLICATION_JSON`, check the effective ports before launching. Spring Boot rejects an occupied bind address.
- Verification was local to Windows. Hosted CI, Docker, production and actual delivery through an external messaging service were outside this run.
- To roll back, stop the application and clear the video settings from the places you configured. Remove the three `app.video.*` lines from `.invitemagic-local.properties` on this checkout. If using the manual fallback, close that terminal or clear its three `APP_VIDEO_*` variables. Remove any video entries from the IntelliJ Run Configuration and restart normally. There is no schema rollback for the launcher.

## Camera motion follow-up

FFmpeg's `zoompan` rounds crop coordinates to the input's chroma grid. Feeding it 1080 × 1920 YUV 4:2:0 allowed the camera to stall and then jump two pixels in one frame. `FfmpegCommands.java` now uses a 3× YUV 4:4:4 intermediate for animated stills and converts back to YUV 4:2:0 at the original output size. The camera paths, transitions, and output frame rate are preserved. The larger intermediate takes more processing time. [FFmpeg zoompan source](https://ffmpeg.org/doxygen/trunk/vf__zoompan_8c_source.html)

`VideoRealEncoderTests.java` now measures movement frame by frame using a synthetic stripe. The largest pan step fell from 2.104 to 0.447 pixels and the largest zoom step fell from 1.765 to 0.245 pixels. Tracking the same opening patch across the first 100 frames of both wedding MP4s reduced the largest measured step from 2.051 to 0.311 pixels. The engine and real encoder suite reported 7 passed, 0 failed, 0 skipped.

The updated 27.500-second, 1080 × 1920 H.264/AAC render completed in 61.133 seconds in the disposable browser run. Chromium played and downloaded it, FFprobe counted 825 frames at 30 fps, and FFmpeg fully decoded both streams. Restart the backend and submit a new render to get the corrected camera motion. Published MP4s retain the footage they were rendered with. [Updated MP4](../target/video-configuration-fix/invitemagic-video-smooth.mp4) · [Browser acceptance log](../target/video-configuration-fix/smooth-browser.log)
