'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { parseAllowedOrigins, consumeRateLimit } = require('../security.cjs');

test('origin allowlist is exact, trimmed and empty by default', () => {
  assert.equal(parseAllowedOrigins('').size, 0);
  const origins = parseAllowedOrigins(' https://app.example , null,,https://staging.example ');
  assert.deepEqual([...origins], ['https://app.example', 'null', 'https://staging.example']);
  assert.equal(origins.has('https://evil.example'), false);
});

test('rate limiter allows configured requests and rejects the next one', () => {
  const buckets = new Map();
  assert.equal(consumeRateLimit(buckets, 'ip', 1000, 60000, 2).allowed, true);
  assert.equal(consumeRateLimit(buckets, 'ip', 2000, 60000, 2).allowed, true);
  const blocked = consumeRateLimit(buckets, 'ip', 3000, 60000, 2);
  assert.equal(blocked.allowed, false);
  assert.equal(blocked.retryAfterMs, 58000);
});

test('rate limiter resets after the window expires', () => {
  const buckets = new Map();
  consumeRateLimit(buckets, 'ip', 1000, 10000, 1);
  assert.equal(consumeRateLimit(buckets, 'ip', 11000, 10000, 1).allowed, true);
});
