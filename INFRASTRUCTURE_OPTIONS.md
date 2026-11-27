# Waffly-aruu infrastructure options — 27 November 2026

## Build and test infrastructure

### GitHub Actions

The repository already has a workflow for Node regression tests, Android unit tests, and a debug APK. It now also generates the Gradle 8.13 Wrapper from the pinned Gradle distribution and uploads those wrapper files as an artifact. This is useful because the source project currently has no checked-in wrapper, while some remote Gradle builders expect one.

### Limrun

Limrun documents a remote Gradle builder that syncs a project, runs its Gradle wrapper, uploads build artifacts to Limrun Asset Storage, and can attach an Android emulator to the build. Build-uploaded assets have a default 14-day lifetime. This storage is for build artifacts, not for a user's personal music library.

The Limrun Android emulator for this project was provisioned during this session and reached `ready`. No Waffly-aruu APK exists yet, so the emulator is waiting for an installable build. The current execution environment has no `lim` CLI or Limrun API key, so the remote Gradle build itself has not been started here.

Official references:
- https://docs.limrun.com/docs/android/build-with-gradle
- https://docs.limrun.com/docs

### Firebase Test Lab

Firebase Test Lab can run Android tests on hosted virtual and physical devices and integrates with CI. It is a useful second-stage compatibility check after we have a valid APK and instrumentation/UI tests. It is not a replacement for the first successful Gradle build.

Official references:
- https://firebase.google.com/docs/test-lab/
- https://firebase.google.com/docs/test-lab/android/available-testing-devices

## User-library cloud storage (separate from build artifact storage)

Waffly-aruu currently saves local-library data on the device. Cloud sync is not implemented. Two reasonable backends are:

- **Firebase Authentication + Cloud Storage + Firestore:** Android SDK support and user-aware Storage Security Rules. Firebase Storage defaults to requiring authentication for file access. Rules can scope files to a user's UID.
- **Supabase Auth + Storage + Postgres:** Storage integrates with row-level security. Uploads are denied by default until explicit policies are configured, which is a safer starting point for private libraries.

Official references:
- https://firebase.google.com/docs/storage/android/upload-files
- https://firebase.google.com/docs/storage/security
- https://supabase.com/docs/guides/storage/security/access-control
- https://supabase.com/docs/guides/storage

No provider has been selected or connected. We should not enable public buckets or put service-role credentials in the Android app. A cloud-sync implementation needs an explicit backend choice, account/auth design, per-user access rules, storage limits, deletion/export behavior, and a decision about whether the app uploads audio files or only playlist/library metadata.

## Current blockers

- GitHub repository access is not yet granted to the ChatGPT GitHub app.
- The project has no checked-in Gradle Wrapper yet. The updated CI workflow will generate and upload one on its first run.
- No debug APK has been built, so the cloud emulator cannot install Waffly-aruu yet.
- Limrun's remote Gradle builder requires its CLI/authentication, which are not present in this execution environment.
- User-library cloud sync requires a backend choice and user-owned project credentials; these must not be guessed or embedded in source.
