'use strict';

// Waffly-aruu recognition gateway.
// Secrets belong in environment variables on this server, never in index.html.
const express = require('express');
const cors = require('cors');
const multer = require('multer');
const crypto = require('node:crypto');
const { spawn } = require('node:child_process');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const { parseAllowedOrigins, consumeRateLimit } = require('./security.cjs');

const app = express();
app.disable('x-powered-by');
const allowedOrigins = parseAllowedOrigins(process.env.ALLOWED_ORIGIN);
// Fail closed: explicitly list the app's origin. Native file:// WebViews commonly
// send Origin: null; add the literal 'null' only if that is the deployed client.
app.use(cors({ origin: allowedOrigins.size ? [...allowedOrigins] : false }));
const upload = multer({ storage: multer.memoryStorage(), limits: { fileSize: 50 * 1024 * 1024 } });
const RATE_WINDOW_MS = 10 * 60 * 1000;
const RATE_MAX = 12;
const rateBuckets = new Map();
let activeRecognitions = 0;
const MAX_ACTIVE_RECOGNITIONS = 3;

function recognitionRateLimit(req, res, next) {
  const key = req.ip || req.socket.remoteAddress || 'unknown';
  const result = consumeRateLimit(rateBuckets, key, Date.now(), RATE_WINDOW_MS, RATE_MAX);
  res.setHeader('RateLimit-Limit', String(RATE_MAX));
  res.setHeader('RateLimit-Remaining', String(result.remaining));
  if (!result.allowed) {
    res.setHeader('Retry-After', String(Math.ceil(result.retryAfterMs / 1000)));
    return res.status(429).json({ status: 'error', error: 'Too many recognition requests. Please wait and try again.' });
  }
  if (rateBuckets.size > 2000) {
    const cutoff = Date.now() - RATE_WINDOW_MS;
    for (const [ip, bucket] of rateBuckets) if (bucket.startedAt < cutoff) rateBuckets.delete(ip);
  }
  next();
}

function recognitionCapacity(req, res, next) {
  if (activeRecognitions >= MAX_ACTIVE_RECOGNITIONS) {
    return res.status(503).json({ status: 'error', error: 'Recognition is busy. Please try again shortly.' });
  }
  activeRecognitions += 1;
  let released = false;
  const release = () => { if (!released) { released = true; activeRecognitions = Math.max(0, activeRecognitions - 1); } };
  res.locals.releaseRecognitionSlot = release;
  next();
}
app.get('/health', (_req, res) => res.json({ ok: true, service: 'waffly-aruu-recognition' }));

function normalizedMatch(title, artist, album, artwork, provider, extra = {}) {
  if (!title) return null;
  return { title, artist: artist || '', album: album || '', artwork: artwork || '', provider, ...extra };
}


async function normalizeMicrophoneSample(buffer) {
  // Android browsers commonly record WebM/Opus. Convert to a broadly accepted
  // mono WAV sample before sending it to hosted recognition providers.
  const dir = await fs.mkdtemp(path.join(os.tmpdir(), 'waffly-audio-'));
  const input = path.join(dir, 'input.audio');
  const output = path.join(dir, 'sample.wav');
  try {
    await fs.writeFile(input, buffer);
    await new Promise((resolve, reject) => {
      const child = spawn(process.env.FFMPEG_PATH || 'ffmpeg', [
        '-hide_banner', '-loglevel', 'error', '-y', '-i', input,
        '-t', '12', '-vn', '-ac', '1', '-ar', '44100', '-f', 'wav', output
      ], { timeout: 30000 });
      let stderr = '';
      child.stderr.on('data', d => stderr += d);
      child.on('error', reject);
      child.on('close', code => code === 0 ? resolve() : reject(new Error(stderr || `ffmpeg exited ${code}`)));
    });
    return await fs.readFile(output);
  } finally {
    await fs.rm(dir, { recursive: true, force: true });
  }
}

async function auddRecognize(buffer, filename) {
  if (!process.env.AUDD_API_TOKEN) return null;
  const form = new FormData();
  form.append('api_token', process.env.AUDD_API_TOKEN);
  form.append('return', 'spotify,apple_music,musicbrainz');
  form.append('file', new Blob([buffer]), filename || 'sample.audio');
  const response = await fetch('https://api.audd.io/', { method: 'POST', body: form, signal: AbortSignal.timeout(25000) });
  if (!response.ok) throw new Error(`AudD HTTP ${response.status}`);
  const data = await response.json();
  if (data.status !== 'success' || !data.result) return null;
  const r = data.result;
  return normalizedMatch(r.title, r.artist, r.album, r.song_link || r.apple_music?.artwork || '', 'AudD', { songLink: r.song_link || '', spotify: r.spotify?.external_urls?.spotify || r.spotify?.uri || '' });
}

async function acrcloudRecognize(buffer) {
  const { ACRCLOUD_HOST: host, ACRCLOUD_ACCESS_KEY: accessKey, ACRCLOUD_ACCESS_SECRET: accessSecret } = process.env;
  if (!host || !accessKey || !accessSecret) return null;
  const timestamp = String(Math.floor(Date.now() / 1000));
  const stringToSign = ['POST', '/v1/identify', accessKey, 'audio', '1', timestamp].join('\n');
  const signature = crypto.createHmac('sha1', accessSecret).update(stringToSign).digest('base64');
  const form = new FormData();
  form.append('access_key', accessKey);
  form.append('data_type', 'audio');
  form.append('signature_version', '1');
  form.append('signature', signature);
  form.append('sample_bytes', String(buffer.length));
  form.append('timestamp', timestamp);
  form.append('sample', new Blob([buffer]), 'sample.audio');
  const response = await fetch(`https://${host}/v1/identify`, { method: 'POST', body: form, signal: AbortSignal.timeout(25000) });
  if (!response.ok) throw new Error(`ACRCloud HTTP ${response.status}`);
  const data = await response.json();
  if (data.status?.code !== 0) return null;
  const r = data.metadata?.music?.[0];
  if (!r) return null;
  const artist = (r.artists || []).map(x => x.name).filter(Boolean).join(', ');
  const artwork = r.album?.cover || '';
  return normalizedMatch(r.title, artist, r.album?.name, artwork, 'ACRCloud', { confidence: r.score });
}

function runFpcalc(filePath) {
  return new Promise((resolve, reject) => {
    const child = spawn(process.env.FPCALC_PATH || 'fpcalc', ['-json', filePath], { timeout: 30000 });
    let stdout = '', stderr = '';
    child.stdout.on('data', d => stdout += d);
    child.stderr.on('data', d => stderr += d);
    child.on('error', reject);
    child.on('close', code => {
      if (code !== 0) return reject(new Error(`fpcalc failed: ${stderr || code}`));
      try { resolve(JSON.parse(stdout)); } catch { reject(new Error('Could not parse Chromaprint output.')); }
    });
  });
}

async function acoustIdLookup(fingerprint, duration) {
  if (!process.env.ACOUSTID_CLIENT_KEY) return null;
  const body = new URLSearchParams({
    client: process.env.ACOUSTID_CLIENT_KEY,
    fingerprint,
    duration: String(Math.round(duration)),
    meta: 'recordings+releasegroups+compress'
  });
  const response = await fetch('https://api.acoustid.org/v2/lookup', {
    method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' }, body,
    signal: AbortSignal.timeout(20000)
  });
  if (!response.ok) throw new Error(`AcoustID HTTP ${response.status}`);
  const data = await response.json();
  if (data.status !== 'ok') throw new Error('AcoustID lookup failed.');
  const candidates = (data.results || []).flatMap(x => (x.recordings || []).map(r => ({ ...r, score: x.score })))
    .sort((a, b) => (b.score || 0) - (a.score || 0));
  const r = candidates[0];
  if (!r) return null;
  const artist = (r.artists || []).map(x => x.name).filter(Boolean).join(', ');
  const release = r.releasegroups?.[0];
  return normalizedMatch(r.title, artist, release?.title || '', '', 'Chromaprint + AcoustID', { confidence: r.score, musicbrainzId: r.id || '' });
}

async function identifyLocalFile(buffer, originalName) {
  const dir = await fs.mkdtemp(path.join(os.tmpdir(), 'waffly-fp-'));
  const filePath = path.join(dir, path.basename(originalName || 'audio.bin'));
  try {
    await fs.writeFile(filePath, buffer);
    const fp = await runFpcalc(filePath);
    if (!fp.fingerprint || !fp.duration) return null;
    return await acoustIdLookup(fp.fingerprint, fp.duration);
  } finally {
    await fs.rm(dir, { recursive: true, force: true });
  }
}

app.post('/api/recognize', recognitionRateLimit, recognitionCapacity, upload.single('audio'), async (req, res) => {
  const releaseSlot = res.locals.releaseRecognitionSlot || (() => {});
  if (!req.file) { releaseSlot(); return res.status(400).json({ status: 'error', error: 'No audio file received.' }); }
  const source = req.body.source || 'microphone'; // microphone or in-app samples use cloud recognition; local-file uses Chromaprint/AcoustID
  if (!['microphone', 'in-app', 'local-file'].includes(source)) { releaseSlot(); return res.status(400).json({ status: 'error', error: 'Unsupported recognition source.' }); }
  try {
    let match = null;
    if (source === 'local-file') {
      match = await identifyLocalFile(req.file.buffer, req.file.originalname);
      return res.json({ status: match ? 'ok' : 'no_match', provider: match?.provider || 'Chromaprint + AcoustID', result: match });
    }
    const failures = [];
    // First provider, then fallback. The client never receives provider secrets.
    let sample = req.file.buffer;
    try { sample = await normalizeMicrophoneSample(req.file.buffer); } catch (e) { failures.push(`Audio conversion: ${e.message}`); }
    try { match = await auddRecognize(sample, 'nearby-sample.wav'); } catch (e) { failures.push(`AudD: ${e.message}`); }
    if (!match) {
      try { match = await acrcloudRecognize(sample); } catch (e) { failures.push(`ACRCloud: ${e.message}`); }
    }
    if (match) return res.json({ status: 'ok', provider: match.provider, result: match });
    if (!process.env.AUDD_API_TOKEN && !process.env.ACRCLOUD_HOST) {
      return res.status(503).json({ status: 'error', error: 'No cloud recognition provider is configured. Add AudD or ACRCloud credentials to the server environment.' });
    }
    return res.json({ status: 'no_match', provider: 'AudD → ACRCloud fallback', result: null, details: failures });
  } catch (e) {
    console.error('Recognition error:', e);
    return res.status(500).json({ status: 'error', error: 'Recognition server could not process this audio.' });
  } finally {
    releaseSlot();
  }
});

app.use((err, req, res, next) => {
  if (res.locals.releaseRecognitionSlot) res.locals.releaseRecognitionSlot();
  if (res.headersSent) return next(err);
  if (err instanceof multer.MulterError) {
    const status = err.code === 'LIMIT_FILE_SIZE' ? 413 : 400;
    return res.status(status).json({ status: 'error', error: status === 413 ? 'Audio upload is too large (50 MB maximum).' : 'Audio upload could not be accepted.' });
  }
  console.error('Unhandled request error:', err);
  return res.status(500).json({ status: 'error', error: 'Recognition server could not process this request.' });
});

const port = Number(process.env.PORT || 8787);
app.listen(port, () => console.log(`Waffly-aruu recognition server listening on ${port}`));
