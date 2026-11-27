# Waffly-aruu development status — 27 November 2026

This report distinguishes source changes from verified runtime behaviour. A source implementation is not considered complete until it builds and passes the relevant device tests.

## Changes in this update

- Added a GitHub Actions workflow that runs web/server regression tests, installs JDK 17 and Android SDK 36, provisions Gradle 8.13 on the hosted runner, runs Android unit tests, assembles a debug APK, uploads build diagnostics even on failure, and uploads the APK as a workflow artifact. It supports push, pull-request and manual dispatch triggers. The workflow now also generates the Gradle 8.13 Wrapper on the hosted runner and uploads the wrapper files as a separate artifact, creating a route to remote builders that expect a checked-in wrapper. Updated the workflow to current major action versions and added regression assertions for its toolchain. The workflow has been added to source but has not yet run on GitHub.
- Added project-configuration regression tests for the Android SDK/Media3 configuration, manifest playback/security declarations, root/bundled HTML parity, CI workflow and generated-wrapper artifact. Added a root `.gitignore` for build outputs, dependencies, IDE files and local signing material. Added `INFRASTRUCTURE_OPTIONS.md` documenting the researched cloud build, emulator, test-lab and user-library storage options.

- Hardened the Android WebView boundary: only the exact bundled player page (with an empty file host) is allowed as a top-level file navigation, remote top-level navigation is blocked, file-URL cross-origin access is disabled, and the native media bridge accepts only HTTPS streams or content URIs selected by the app and granted to it.
- Fixed a main-thread correctness issue in MediaController connection: its completion listener now posts all WebView operations to the Android main thread and ignores callbacks after Activity destruction. Added a regression test for both protections.
- Improved local-file lookup using display name, file size and picker index. Persistable Android content-URI grants are remembered so previously selected local tracks can be restored after an app restart.
- Added browser local-library persistence: audio blobs are stored in IndexedDB and metadata in local storage. Android local files use persisted content URIs. This is device-local persistence, not cloud sync or reinstall recovery.
- Added a transparent Media3 PCM analyser for Ambient Mode. It reads RMS energy from supported decoded PCM formats, copies the PCM bytes unchanged, and only measures while Ambient Mode is active. The WebView receives the level signal while Ambient Mode is open; a restrained visual fallback remains for paths that do not expose supported PCM.
- The PCM processing path does not request hardware audio offload. The analyser does not resample or alter samples, but battery use, latency, gapless behaviour and device output compatibility still need testing.
- Hardened the recognition-server scaffold with an explicit CORS origin allowlist (disabled by default), a process-local limit of 12 requests per IP per 10 minutes, a three-job concurrency cap, source validation and JSON upload errors.
- Added Node regression tests, recognition-server guard tests and JUnit tests for PCM RMS measurement.

## Verification completed

| Check | Result |
|---|---:|
| Root app/bridge/project-config Node tests | 15/15 passed |
| Recognition-server guard tests | 3/3 passed |
| Standalone Kotlin PCM RMS smoke tests | 6/6 passed |
| HTML structure and required Ambient Mode nodes | Passed |
| Inline JavaScript syntax | Passed |
| Root HTML and Android bundled HTML byte comparison | Identical |
| Source ZIP integrity | Passed on the updated archive |
| GitHub Actions workflow | Static configuration checks passed; first hosted run pending |

The PCM helper itself was compiled and exercised with the installed Kotlin compiler. The inline player JavaScript passed `node --check`, and root/bundled HTML parity passed. This does **not** compile the Android app module.

## Not verified / release blockers

- Android Gradle sync, Kotlin Android compilation, APK assembly and Android JUnit execution have not run. This environment has no Android SDK, Gradle installation or Gradle wrapper JAR. A Limrun cloud Android emulator was provisioned and reached `ready`, but no Waffly-aruu APK exists to install. The Limrun CLI/API authentication needed to start its remote Gradle builder is not available in this execution environment.
- No APK exists in this update. No Ramus or Limrun emulator install, screenshot, lock-screen, notification, Bluetooth or physical-device test has been completed.
- Native PCM integration is source-only until the Android module builds. The Media3 API integration must be compile-checked against the declared Media3 1.11.1 dependency.
- Crossfade is not implemented. Gapless playlist transitions are not crossfade.
- Audius is the only live streaming provider. Smart recovery cannot switch to another provider until an additional authorised provider adapter is implemented.
- Spotify OAuth, playlist import/write actions and Spotify app integration are not implemented in this source package. Spotify audio is not streamed directly.
- The recognition server is a scaffold, not deployed. It needs HTTPS hosting, ffmpeg, fpcalc for local-file fingerprinting, provider credentials and a configured exact CORS origin. Its in-memory rate limiter is not a substitute for authenticated user quotas or a shared production rate-limit store.
- No Waffly account backend, Google sign-in, cloud sync, public/private profile system, follow graph, notifications backend, social playlists or listening-statistics service is implemented here.
- The current UI remains a compact Library / Discover / Identify / Settings player, not the full planned Home / Profile / social redesign.
- Local library persistence is device-local. It does not survive uninstall/reinstall and is not cloud-synced.

## Next technical gates

1. Push the project to GitHub and run the `Waffly-aruu Android CI` workflow (or open a pull request). Download the uploaded build log if it fails, then fix every Gradle compile/test error surfaced by the hosted build.
2. Build `assembleDebug`, install on an Android 16-class device/emulator, and test local files, MediaSession controls, background playback, queue transitions, audio focus and process recreation.
3. Verify native PCM level reporting and Ambient Mode readability/lyrics on actual devices; measure battery and playback latency with the PCM processor enabled.
4. Decide whether to keep the PCM analysis path always available or make it a user-selectable Ambient Mode performance option. Do not re-enable offload without confirming the analyser still receives PCM.
5. Deploy the recognition backend with explicit CORS, provider terms/quotas and authenticated user limits.
6. Integrate only authorised additional music providers and the official Spotify OAuth/API workflows; then implement the planned account, profile, privacy, sync and social services.
