const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const read = (relative) => fs.readFileSync(path.join(root, relative), 'utf8');

test('Android project uses a consistent Media3 version and supported SDK baseline', () => {
  const app = read('android/app/build.gradle.kts');
  assert.match(app, /compileSdk\s*=\s*36/);
  assert.match(app, /minSdk\s*=\s*23/);
  assert.match(app, /targetSdk\s*=\s*35/);
  assert.match(app, /val media3\s*=\s*"1\.11\.1"/);
  assert.match(app, /media3-exoplayer:\$media3/);
  assert.match(app, /media3-session:\$media3/);
});

test('Android manifest declares media playback foreground service safely', () => {
  const manifest = read('android/app/src/main/AndroidManifest.xml');
  assert.match(manifest, /FOREGROUND_SERVICE_MEDIA_PLAYBACK/);
  assert.match(manifest, /foregroundServiceType="mediaPlayback"/);
  assert.match(manifest, /usesCleartextTraffic="false"/);
  assert.match(manifest, /allowBackup="false"/);
});

test('Android app ships the exact current root HTML player', () => {
  const rootHtml = fs.readFileSync(path.join(root, 'index.html'));
  const bundledHtml = fs.readFileSync(path.join(root, 'android/app/src/main/assets/index.html'));
  assert.deepEqual(bundledHtml, rootHtml);
});

test('GitHub Actions includes manual Android build and test workflow', () => {
  const workflow = read('.github/workflows/android-ci.yml');
  assert.match(workflow, /workflow_dispatch:/);
  assert.match(workflow, /:app:testDebugUnitTest/);
  assert.match(workflow, /:app:assembleDebug/);
  assert.match(workflow, /upload-artifact@v4/);
  assert.match(workflow, /actions\/checkout@v7/);
  assert.match(workflow, /actions\/setup-node@v7/);
  assert.match(workflow, /node-version:\s*'24'/);
  assert.match(workflow, /actions\/setup-java@v6/);
  assert.match(workflow, /android-actions\/setup-android@v4/);
  assert.match(workflow, /gradle\/actions\/setup-gradle@v6/);
  assert.match(workflow, /gradle-version:\s*'8\.13'/);
  assert.match(workflow, /Generate Gradle 8\.13 wrapper for remote builders/);
  assert.match(workflow, /gradle --no-daemon --console=plain -p android wrapper --gradle-version 8\.13 --distribution-type bin/);
  assert.match(workflow, /waffly-aruu-gradle-wrapper/);
  assert.match(workflow, /platforms;android-36/);
  assert.match(workflow, /Upload Android build diagnostics/);
});


test('WebView navigation only permits the exact bundled player and performs WebView work on main thread', () => {
  const activity = read('android/app/src/main/java/com/waffly/aruu/MainActivity.kt');
  assert.match(activity, /uri\.scheme == "file"[\s\S]*?uri\.host\.isNullOrEmpty\(\)[\s\S]*?uri\.path == "\/android_asset\/index\.html"/);
  assert.match(activity, /mainHandler\.post \{[\s\S]*?webView\.loadUrl\("file:\/\/\/android_asset\/index\.html"\)/);
});

test('Ambient spectrum and lyrics use non-overlapping reserved screen bands', () => {
  const html = read('index.html');
  assert.match(html, /#a-spectrum[{][^}]*top:7%;[^}]*height:18vh;[^}]*max-height:180px/);
  assert.match(html, /#a-lyrics[{][^}]*top:57%;[^}]*transform:translateY\(-50%\);[^}]*max-height:34vh/);
  assert.match(html, /#a-lyrics \.plain[{][^}]*max-height:30vh/);
  assert.match(html, /prefers-reduced-motion:reduce/);
  assert.match(html, /#a-lyrics[{][^}]*background:radial-gradient[(]ellipse at center,rgba[(]0,0,0,[.]92[)]/);
});

test('Local library empty state describes on-device persistence accurately', () => {
  const html = read('index.html');
  assert.match(html, /Your music stays on this device/);
  assert.doesNotMatch(html, /They stay until you close the app/);
});
