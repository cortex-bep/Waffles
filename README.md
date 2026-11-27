# Waffly-aruu

Waffly-aruu is an Android-first music player project. This repository hosts its native Android playback implementation, web player, automated build workflow, and development documentation.

## Current status

- AndroidX Media3 / ExoPlayer playback service and media-session integration are in development.
- The WebView bridge connects the bundled player UI to native playback.
- Ambient Mode can use a native PCM audio-level tap for reactive visuals.
- Android CI workflow is provided in `.github/workflows/android-ci.yml`.

An installable APK has not yet been built and validated from this repository. See `DEV_STATUS.md` and `PLAYBACK_NATIVE_STATUS.md` for implementation status and limitations.
