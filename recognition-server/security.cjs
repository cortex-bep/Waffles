'use strict';

function parseAllowedOrigins(value) {
  return new Set(String(value || '').split(',').map(x => x.trim()).filter(Boolean));
}

function consumeRateLimit(bucketMap, key, now, windowMs, maxRequests) {
  const current = bucketMap.get(key);
  if (!current || now - current.startedAt >= windowMs) {
    bucketMap.set(key, { startedAt: now, count: 1 });
    return { allowed: true, remaining: Math.max(0, maxRequests - 1), retryAfterMs: 0 };
  }
  if (current.count >= maxRequests) {
    return { allowed: false, remaining: 0, retryAfterMs: Math.max(1, windowMs - (now - current.startedAt)) };
  }
  current.count += 1;
  return { allowed: true, remaining: Math.max(0, maxRequests - current.count), retryAfterMs: 0 };
}

module.exports = { parseAllowedOrigins, consumeRateLimit };
