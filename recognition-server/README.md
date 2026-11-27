# Waffly-aruu music recognition gateway

This folder is a **backend companion**, not a hosted service. The HTML app cannot safely call paid recognition providers directly because their API credentials would be exposed. Deploy this server over HTTPS and enter its full `/api/recognize` URL in Waffly-aruu → Settings → Song recognition. Set `ALLOWED_ORIGIN` to exact comma-separated client origins; CORS is disabled by default. A bundled Android `file://` WebView may send the literal `null` origin; allow `null` only after confirming that request origin in device testing.

## Recognition paths

- **Nearby microphone sample:** AudD first, then ACRCloud if AudD has no match or errors.
- **Waffly-aruu in-app playback:** the frontend can record a short copy of the app's own HTML audio playback using Web Audio, then sends it through the same AudD → ACRCloud recognition path. This supports headphones because capture happens before audio is sent to the output device. The app captures up to 12 seconds. Provider credentials stay on this server.
- **Local audio file:** `fpcalc` (Chromaprint) generates an acoustic fingerprint; the server submits it to AcoustID and maps the best returned recording. This path is designed for full/longer audio files and may not recognise every track.

These are complementary paths, not three engines voting on every sample. AudD and ACRCloud are hosted services with their own access terms, quotas and possible costs. AcoustID's public service is for non-commercial use and has rate limits; check its current terms before public/commercial release.

## Requirements

- Node.js 20+
- `fpcalc` from Chromaprint installed on the server and available on PATH
- `ffmpeg` installed on the server to normalize microphone recordings to WAV
- An AudD token and/or ACRCloud credentials for microphone recognition
- An AcoustID client key for local-file fingerprint lookup
- HTTPS deployment for the app/backend connection

## Run locally

```sh
npm install
cp .env.example .env
# Set credentials in your shell or use a local dotenv loader of your choice.
node server.js
```

The server reads environment variables directly; it intentionally does not load `.env` itself. For example:

```sh
export AUDD_API_TOKEN='your-token'
export ACOUSTID_CLIENT_KEY='your-acoustid-client-key'
export ACRCLOUD_HOST='identify-eu-west-1.acrcloud.com'
export ACRCLOUD_ACCESS_KEY='your-access-key'
export ACRCLOUD_ACCESS_SECRET='your-access-secret'
node server.js
```

Set only the providers you have credentials for. Do not commit real secrets or place them in `index.html`.

## API

`POST /api/recognize` as `multipart/form-data`:

- `audio`: audio file/blob
- `source`: `microphone`, `in-app`, or `local-file`

Response: `{ "status": "ok" | "no_match", "provider": "...", "result": { "title", "artist", "album", "artwork", "confidence" } }`.

`GET /health` is a simple health check.

## Basic abuse controls

The gateway applies an in-memory limit of 12 recognition requests per IP per 10 minutes and caps concurrent recognition jobs at three. These controls are process-local; production deployments with multiple instances should add a shared rate-limit store, authenticated user quotas, and monitoring. CORS is fail-closed unless exact origins are configured. CORS is not authentication.

## Important limitations

- This repo's starting ZIP contains only one standalone `index.html`; it is not yet a native Android/Capacitor project. Microphone access requires a secure context (HTTPS or localhost) and user permission.
- The frontend's saved history stores song metadata locally. It does not save recorded microphone samples.
- Chromaprint/AcoustID's database coverage is community-built; a valid fingerprint can still return no match.
- Do not treat returned confidence values from different providers as directly comparable.
- Check each provider's latest pricing, usage rules, privacy terms and attribution requirements before publishing.


The `in-app` source is not a way to capture Spotify or other apps. Capturing external Android playback requires native `AudioPlaybackCapture` and user approval, and the other app must allow capture. Browser-based capture of remote streams can also fail when their servers do not permit CORS.
