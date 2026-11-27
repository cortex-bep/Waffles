# Waffly-aruu Android native playback foundation

This is the first native Android integration for the existing Waffly-aruu player. It uses **AndroidX Media3 1.11.1 / ExoPlayer** and a `MediaSessionService`, rather than trying to keep music alive in a WebView.

## Included in this source build

- Native ExoPlayer owned by an Android `MediaSessionService`.
- Media session integration for Android system media controls, notification controls, lock-screen controls, and supported Bluetooth/headset media buttons.
- Android audio focus handling and automatic pause when headphones are unplugged / audio becomes noisy.
- HTTP/HLS/DASH media source support and Android `content://` local-file playback.
- WebView bridge that routes playback, pause, seek, source changes, and current position through the native player on Android. The HTML player remains usable in a normal browser.
- Media3 playlist support for queued remote and content-URI tracks, enabling the platform's gapless transitions when the source/codec/device support them.
- A transparent decoded-PCM level tap feeds real native playback energy to Ambient Mode when the output path exposes supported PCM; it copies the audio buffers unchanged.
- Configured buffering and bounded network timeouts, plus the existing app-level three-attempt source recovery flow.
- Best-effort last-track/position persistence. Restored playback is paused and requires a user action to resume.
- No forced upsampling or artificial quality enhancement. The original source quality is retained as far as the provider, decoder, Android output path, and connected device allow.

## Build

1. Open the `android/` directory in Android Studio (a recent stable version with Android SDK 36 support).
2. Allow Gradle sync to download the declared Android Gradle Plugin, Kotlin plugin, and Media3 dependencies.
3. Run the `app` configuration on an Android device (min SDK 23; target SDK 35).

This workspace did not contain an Android SDK or Gradle installation, so an APK could not be built or device-tested here. Treat this as Android Studio source, not as a tested release APK.

## Important implementation boundaries

- **Bluetooth codec negotiation** is owned by Android and the connected Bluetooth device. Waffly-aruu does not force a codec or claim a codec/bitrate that the route does not expose.
- **Gapless playback** is provided by the Media3 playlist and is subject to format/device support. The PCM analyser requires a processing path, so this build does not request hardware audio offload. The tap does not alter sample values, but the resulting battery, latency and gapless behaviour still require device testing.
- **Crossfade is not implemented yet.** Media3's standard playlist transition is gapless, not a crossfade mixer. A true crossfade needs a separately tested dual-player audio-mixing controller and a UI setting; it is deliberately not represented as complete.
- The current HTML app only has Audius as a live streaming provider. The native engine does not create additional catalog sources or bypass provider rules.
- The app's existing JavaScript recovery manager retries candidate URLs and restores the last position when switching source. It can only switch to sources that are actually supplied by an authorised provider adapter.
- Notification visibility and background behaviour must be tested on Android versions and device manufacturers, including battery restrictions.
- Spotify audio is not streamed by this player. Any Spotify support must use official Spotify-supported integration paths and their applicable restrictions.

## Key files

- `app/src/main/java/com/waffly/aruu/PlaybackService.kt` — native ExoPlayer and MediaSession lifecycle.
- `app/src/main/java/com/waffly/aruu/MainActivity.kt` — WebView host, MediaController connection, JavaScript bridge, and Android audio-file picker.
- `app/src/main/AndroidManifest.xml` — foreground media-playback service and required permissions.
- `app/src/main/assets/index.html` — web UI integrated with the native audio bridge, with browser fallback.
