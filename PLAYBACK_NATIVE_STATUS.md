# Native playback implementation status

## Implemented in source

- Android Studio project structure with Media3 1.11.1 dependencies.
- MediaSessionService owns ExoPlayer outside the Activity lifecycle.
- MediaController connects the WebView UI to the native playback service.
- Native playback bridge supports prepare, play, pause, stop, seek, and upcoming queue items.
- System media session metadata and playback state are supplied by Media3.
- Foreground media playback service declaration and foreground-service permissions.
- Audio focus handling and pause-on-noisy-route behaviour.
- Media3 custom audio renderer with a transparent PCM level processor and gapless-capable playlist setup; hardware audio offload is not requested in this build because the processor needs decoded PCM.
- Tuned buffering thresholds and HTTP connect/read timeouts.
- Native file chooser maps selected Android content URIs into the Media3 data-source path.
- Existing JavaScript source retry and position-restore logic now controls the native player on Android.

## Not yet verified / remaining

- No Android SDK or Gradle executable was available in the implementation environment; Gradle sync, Kotlin compilation, APK assembly, and physical-device tests have not run.
- Crossfade mixing is not implemented. Gapless playlist transitions are not the same as crossfade.
- A full multi-source fallback cannot be demonstrated until another authorised provider is integrated.
- Bluetooth codec negotiation and notification/lock-screen behaviour need real-device verification.
- Local file access, including persisted content URI grants across restarts, needs device testing with multiple providers and file types.
- The existing web recognition and lyrics subsystems still need native integration and end-to-end testing.


## Ambient Mode / lyrics pass (source changes)

- Visible inset edge illumination with music-energy response in browser playback; known mood/genre metadata may influence edge colour, with cyan-blue neutral fallback when unknown.
- Ambient-only cyan spectrum remains behind the lyric layer; only one synchronized lyric line is shown at a time.
- Plain, untimed lyrics are clearly identified as untimed rather than presented as synchronized.
- LRCLIB exact-signature lookup, search fallback, metadata ranking, timeout/error distinction, retry, and no negative-result cache are implemented in the HTML source.
- These changes passed JavaScript syntax checks, HTML structural parsing, and Node unit tests. They have not yet been exercised in an Android emulator or on a physical phone.
- A native Media3 PCM level tap is now implemented in source using a pass-through `BaseAudioProcessor`: it samples RMS from decoded PCM (8/16/24/32-bit integer and float/double, little- and big-endian variants), copies the original buffer unchanged, and exposes a smoothed-ready energy value to the WebView bridge. The Ambient Mode renderer uses that signal when available and retains a restrained fallback for unsupported output paths. This source change has not yet been Gradle-compiled or device-tested.
- The PCM processor path does not request hardware audio offload, because Media3 documents audio processing chains as PCM-only and not compatible with offload/passthrough. Source-track selection still prefers the highest supported bitrate; audio sample values are not altered by the tap. Battery, latency, gapless behaviour and output-format compatibility must be measured on-device before release.
