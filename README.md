# Waffly-aruu — development source

This package contains the Waffly-aruu music-player web UI, the recognition-server scaffold, playback-recovery logic, and a native Android Media3 playback project. See `DEV_STATUS.md` for the verified state and remaining release blockers.

## Project layout

- `index.html` — browser-compatible Waffly-aruu player UI, Audius discovery/playback, local-library UI with IndexedDB audio persistence in browsers and persisted Android content-URI restoration, lyrics, Ambient Mode, and playback recovery.
- `android/` — Android Studio project using AndroidX Media3 1.11.1 / ExoPlayer, a `MediaSessionService`, a WebView-to-native playback bridge, Android audio-file picker support, and Android media-session controls.
- `recognition-server/` — Node.js recognition gateway scaffold. It is not hosted and needs provider credentials and deployment.
- `PLAYBACK_RECOVERY.md` — existing source retry/fallback behaviour and provider-adapter requirements.
- `PLAYBACK_NATIVE_STATUS.md` — exact native playback implementation and verification status.
- `tests/lyrics-engine.test.cjs` — dependency-free tests for LRC parsing and LRCLIB matching.

## Native Android playback work in this build

The Android project moves actual Android playback out of the Activity/WebView and into a foreground `MediaSessionService`. The service owns ExoPlayer, while the WebView communicates with it through a narrow JavaScript bridge. Browser playback remains available when the HTML is opened outside the Android app.

Included source work:

- Media3 ExoPlayer 1.11.1.
- Background playback through `MediaSessionService`.
- Android system media session for notification, lock-screen, headset, and supported Bluetooth media-button controls.
- Audio focus handling and pause-on-headphone-unplug behaviour.
- Highest supported bitrate track selection without artificial upsampling.
- HTTP/HLS/DASH and Android content-URI source support.
- Playlist queue insertion for upcoming remote/content-URI tracks, with gapless transitions when the format and device support them.
- Buffering configuration, network timeouts, and the existing three-attempt-per-candidate recovery flow.
- Position restoration when the JS recovery manager changes source, plus best-effort last-position persistence in the native service.

**Not complete:** true crossfade mixing, extra streaming providers, end-to-end Android device testing, Gradle compilation, and APK generation. Gapless playback is not the same as crossfade. The project currently has Audius as its only actual streaming provider.

## Ambient Mode and lyrics update

- Edge lighting now uses a visible inset glow with beat-energy-driven brightness and spectrum scaling in browser playback. When reliable mood metadata is present, the edge hue follows it; otherwise it stays cyan-blue rather than guessing.
- The cyan-blue flowing spectrum remains Ambient-only, behind the lyric layer. Ambient Mode shows one synchronized lyric line at a time; unsynchronized plain lyrics are not falsely presented as timed.
- LRCLIB lookup now tries the exact track/artist/duration signature first, then a metadata search fallback. It checks title/artist match quality, accepts plain or synced results, avoids caching misses, and distinguishes unavailable lyrics from request/network errors. A retry action is available after a miss or error.
- Browser playback feeds a Web Audio analyser for beat-reactive visuals. The Android source now includes a pass-through Media3 PCM processor that samples RMS energy and bridges it to Ambient Mode when decoded PCM is available. The Activity-to-WebView connection is posted onto the main thread, and WebView navigation is restricted to the exact bundled asset URL. It copies audio buffers unchanged; the app uses a restrained fallback when the active output path cannot provide PCM samples. This native bridge is source-implemented but still awaits a successful Android build and device test.

## Build and test

Run `npm run test:all` at the project root for the web/bridge/project-configuration regression tests and recognition-server guard tests (15 root tests and 3 server tests in the 27 November 2026 source update). The pure Kotlin PCM meter also has JUnit tests under `android/app/src/test/`.

A GitHub Actions workflow is included at `.github/workflows/android-ci.yml`. It provisions JDK 17, Android SDK 36 and the Gradle 8.13 distribution on the hosted runner (so this source archive does not need a generated Gradle wrapper JAR), runs the Node and Android JUnit tests, assembles the debug APK, uploads build diagnostics on success or failure, and uploads `app-debug.apk` as a 14-day workflow artifact. Push the project to a GitHub repository, open the Actions tab, select **Waffly-aruu Android CI**, and choose **Run workflow**. The workflow has not yet completed a hosted run.

Alternatively, open the `android/` directory in Android Studio with Android SDK 36 support, allow Gradle sync, run `:app:testDebugUnitTest`, then run the `app` configuration on a real Android device. The implementation environment used for this update has no Android SDK or Gradle executable, and outbound access to the npm registry is unavailable. Therefore the Android project has not been compiled, installed, or device-tested here, and this ZIP is source code rather than an APK.

Before release, test background playback after locking the screen, notification/lock-screen controls, Bluetooth/headset media buttons, route changes, Wi-Fi/mobile network changes, local files from multiple document providers, source failure and recovery, and position preservation. Also verify Android 13+ notification presentation and manufacturer-specific battery restrictions.

## Provider and platform boundaries

- Only authorised, genuinely available streams may be played. No DRM, ads, subscription, or provider restrictions are bypassed.
- The engine does not invent higher bitrate audio. It selects the highest supported track supplied by the source and supported by the device. The PCM tap does not resample or modify samples, but it means this build does not request hardware audio offload; test output compatibility, gapless transitions, battery use and latency before release.
- Bluetooth codec negotiation is handled by Android and the connected device; Waffly-aruu does not force an unsupported codec.
- Spotify playback is not streamed directly by this player. Spotify features must use official supported integration paths.
- Recognition credentials remain server-side; do not place provider secrets in the HTML or Android client.
