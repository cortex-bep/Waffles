const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');

const html = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
const scriptStart = html.indexOf('<script>') + '<script>'.length;
const scriptEnd = html.indexOf('</script>', scriptStart);
const source = html.slice(scriptStart, scriptEnd);

function makeContext(fetchImpl = async () => { throw new Error('Unexpected fetch'); }) {
  const pieces = [
    source.slice(source.indexOf('const TAG ='), source.indexOf('async function lrc(')),
    source.slice(source.indexOf('async function lrc('), source.indexOf('function waitDuration(')),
    source.slice(source.indexOf('function normMeta('), source.indexOf('let lyricsRequestToken')),
    source.slice(source.indexOf('async function fetchLyrics('), source.indexOf('async function loadLyrics(')),
    'this.parseLrc=parseLrc; this.normMeta=normMeta; this.lyricMatchScore=lyricMatchScore; this.fetchLyrics=fetchLyrics;'
  ];
  const context = {
    URL, AbortController, setTimeout, clearTimeout, Promise, Math, String, Number, Object,
    Map, fetch: fetchImpl, lyricsCache: new Map(), waitDuration: async t => Number(t.dur) || 0
  };
  vm.createContext(context);
  vm.runInContext(pieces.join('\n'), context);
  return context;
}

test('parses LRC timestamps, centiseconds and repeated timestamps', () => {
  const c = makeContext();
  const rows = c.parseLrc('[00:01.20]First\n[00:02.45]Second\n[00:03.00][00:04.00]Repeated');
  assert.equal(rows.length, 4);
  assert.equal(rows[0].t, 1200);
  assert.equal(rows[1].t, 2450);
  assert.equal(rows[2].t, 3000);
  assert.equal(rows[3].t, 4000);
  assert.equal(rows[3].text, 'Repeated');
});

test('normalises featured artists and ranks the correct track above unrelated results', () => {
  const c = makeContext();
  assert.equal(c.normMeta('Artist feat. Guest'), 'artist');
  const wanted = { title: 'I Want to Live', artist: 'Borislav Slavov' };
  const exact = c.lyricMatchScore({ trackName: wanted.title, artistName: wanted.artist, duration: 233 }, wanted, 233);
  const wrong = c.lyricMatchScore({ trackName: 'Different Song', artistName: 'Other Artist', duration: 180 }, wanted, 233);
  assert.ok(exact >= 17);
  assert.ok(wrong < 9);
});

test('uses LRCLIB exact signature lookup first and accepts synced lyrics', async () => {
  const calls = [];
  const record = { trackName: 'I Want to Live', artistName: 'Borislav Slavov', duration: 233, instrumental: false, syncedLyrics: '[00:01.00]Line one\n[00:02.00]Line two', plainLyrics: 'Line one\nLine two' };
  const c = makeContext(async url => {
    calls.push(String(url));
    return { status: 200, ok: true, headers: { get: () => 'application/json' }, json: async () => record };
  });
  const result = await c.fetchLyrics({ id: 'song-1', title: 'I Want to Live', artist: 'Borislav Slavov', dur: 233 });
  assert.equal(result.status, 'synced');
  assert.equal(result.lines.length, 2);
  assert.match(calls[0], /\/api\/get\?/);
  assert.match(calls[0], /duration=233/);
});

test('falls back to search when exact signature is not found', async () => {
  const calls = [];
  const record = { trackName: 'I Want to Live', artistName: 'Borislav Slavov', duration: 233, instrumental: false, plainLyrics: 'Plain lyric text', syncedLyrics: null };
  const c = makeContext(async url => {
    calls.push(String(url));
    if (String(url).includes('/api/get?')) return { status: 404, ok: false, headers: { get: () => 'application/json' }, json: async () => ({}) };
    return { status: 200, ok: true, headers: { get: () => 'application/json' }, json: async () => [record] };
  });
  const result = await c.fetchLyrics({ id: 'song-2', title: 'I Want to Live', artist: 'Borislav Slavov', dur: 233 });
  assert.equal(result.status, 'plain');
  assert.ok(calls.some(url => url.includes('/api/search?')));
});
