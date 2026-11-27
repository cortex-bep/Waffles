'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const main = fs.readFileSync(path.join(__dirname, '../android/app/src/main/java/com/waffly/aruu/MainActivity.kt'), 'utf8');
const html = fs.readFileSync(path.join(__dirname, '../index.html'), 'utf8');
const service = fs.readFileSync(path.join(__dirname, '../android/app/src/main/java/com/waffly/aruu/PlaybackService.kt'), 'utf8');
const pcm = fs.readFileSync(path.join(__dirname, '../android/app/src/main/java/com/waffly/aruu/PcmRms.kt'), 'utf8');

test('native bridge accepts only HTTPS streams and app-selected content URIs', () => {
  assert.match(main, /"https"\s*->\s*!uri\.host\.isNullOrBlank\(\)/);
  assert.match(main, /"content"\s*->\s*isKnownLocalUri\(uri\)/);
  assert.match(main, /rememberPersistedLocalUri\(uri\)/);
  assert.match(main, /KEY_LOCAL_URIS/);
  assert.match(main, /else\s*->\s*false/);
});

test('privileged WebView bridge is not exposed to remote top-level pages', () => {
  assert.match(main, /addJavascriptInterface\(NativePlaybackBridge\(\),\s*"WafflyAndroid"\)/);
  assert.match(main, /shouldOverrideUrlLoading[\s\S]*?uri\.scheme\s*==\s*"file"[\s\S]*?uri\.path\s*==\s*"\/android_asset\/index\.html"/);
  assert.match(main, /allowUniversalAccessFromFileURLs\s*=\s*false/);
});

test('local file lookup includes file size and picker index to reduce filename collisions', () => {
  assert.match(main, /resolveLocalUri\(displayName:\s*String,\s*sizeBytes:\s*Long,\s*index:\s*Int\)/);
  assert.match(html, /resolveLocalUri\(f\.name,\s*f\.size,\s*fileIndex\)/);
});

test('native playback remains owned by a MediaSessionService', () => {
  assert.match(service, /class PlaybackService\s*:\s*MediaSessionService/);
  assert.match(service, /ExoPlayer\.Builder\(this,\s*renderersFactory\)/);
  assert.match(service, /MediaSession\.Builder\(this,\s*player\)/);
});

test('native Ambient Mode receives decoded PCM RMS through a transparent processor', () => {
  assert.match(service, /setAudioProcessors\(arrayOf\(audioLevelProcessor\)\)/);
  assert.match(service, /PcmRms\.measure\(inputBuffer, it\)/);
  assert.match(service, /if \(PlaybackAudioTap\.enabled\)/);
  assert.match(main, /setAmbientMeterEnabled\(enabled:\s*Boolean\)/);
  assert.match(html, /setAmbientMeterEnabled\(true\)/);
  assert.match(html, /setAmbientMeterEnabled\(false\)/);
  assert.match(service, /output\.put\(inputBuffer\)/);
  assert.match(main, /put\("audioLevel", if \(playing && ready && PlaybackAudioTap\.available\)/);
  assert.match(html, /nativeState\.audioLevelAvailable/);
  assert.match(pcm, /fun measure\(input: ByteBuffer, encoding: PcmSampleEncoding\)/);
});

test('local music library has durable browser blob storage and Android URI restoration', () => {
  assert.match(html, /indexedDB\.open\('waffly-aruu-local-library'/);
  assert.match(html, /saveLocalAudioBlob\(id, f\)/);
  assert.match(html, /restoreLocalTracks\(\)/);
  assert.match(html, /row\.src\.startsWith\('content:\/\/'\)/);
});
