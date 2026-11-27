# Waffly-aruu Smart Stream Recovery

This update adds a bounded playback recovery manager to the existing web player.

## Current behaviour

- A selected track's primary stream is attempted up to 3 times.
- Each source has a short startup timeout; failures are caught instead of leaving the UI indefinitely waiting.
- If additional authorised playback adapters are registered, their source lookups run concurrently and their candidates are tried after the primary source fails.
- Candidate ordering can prefer the source that previously worked for that track, then prefer a higher declared quality tier.
- If a stream fails after it has started, the player attempts the next available candidate and seeks to the previous playback position where possible.
- The player displays a short status such as `Trying Audius · attempt 2/3` or `Switching to ...`.
- A successful provider is remembered locally for later attempts.

## Important current limitation

The supplied project currently has one actual streaming provider: Audius. Therefore, retries and failure handling work for Audius, and the adapter interface is ready for additional providers, but there is not yet a second live extension to switch to. No source is fabricated. An additional provider must be integrated with its own API, licensing/usage checks, and real playable stream resolver before cross-provider fallback can happen.

## Adapter contract

An authorised provider can register at runtime through `window.WafflyPlaybackExtensions.register(adapter)`:

```js
window.WafflyPlaybackExtensions.register({
  id: 'provider-id',
  label: 'Provider name',
  supports(track) {
    // Return true only when this provider can lawfully resolve this track.
    return Boolean(track.title && track.artist);
  },
  async resolve(track) {
    // Return one or more real stream candidates from the provider's permitted API.
    return [{
      url: 'https://provider.example/authorised-stream',
      label: 'Provider name',
      quality: 'high' // lossless | high | standard | low | source
    }];
  }
});
```

Do not use this interface to bypass subscriptions, advertisements, DRM, access controls, or provider restrictions. The adapter must return a stream the app is authorised to play.

## Ambient screen

The existing ambient screen and its settings (edge glow, lyrics, keep-screen-awake, and idle auto-start) are preserved unchanged in this update.

## Validation performed

- JavaScript syntax check (`node --check`) passed.
- ZIP archive integrity check passed.

This is still a web project. A native Android/Media3 project, background playback service, and installable APK are separate later milestones.
