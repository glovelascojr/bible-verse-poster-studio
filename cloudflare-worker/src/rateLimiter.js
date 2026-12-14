/**
 * Best-effort per-isolate bounded LRU sliding-window rate limiter for Cloudflare Workers Free.
 *
 * Tradeoff (Workers Free Plan):
 * - Does not use paid Durable Objects, KV writes, or paid Analytics Engine bindings.
 * - Limits are enforced per active V8 isolate rather than globally across all Cloudflare POPs,
 *   and reset if the isolate is evicted or restarted.
 */
export class InMemoryRateLimiter {
  constructor({
    windowMs = 60_000,
    maxRequests = 30,
    maxBuckets = 2000,
    nowMs = () => Date.now(),
  } = {}) {
    this.windowMs = windowMs;
    this.maxRequests = maxRequests;
    this.maxBuckets = maxBuckets;
    this.nowMs = nowMs;
    this.buckets = new Map();
  }

  consume(rawKey) {
    const key = String(rawKey || "anonymous");
    const now = this.nowMs();
    const existing = this.buckets.get(key);

    if (!existing || now >= existing.resetAtMs) {
      if (this.buckets.size >= this.maxBuckets && !this.buckets.has(key)) {
        const oldestKey = this.buckets.keys().next().value;
        if (oldestKey !== undefined) {
          this.buckets.delete(oldestKey);
        }
      }
      const resetAtMs = now + this.windowMs;
      const bucket = { count: 1, resetAtMs };
      this.buckets.set(key, bucket);
      return {
        allowed: true,
        limit: this.maxRequests,
        remaining: Math.max(0, this.maxRequests - 1),
        resetEpochSeconds: Math.ceil(resetAtMs / 1000),
        retryAfterSeconds: 0,
      };
    }

    // Refresh insertion order for bounded LRU eviction
    this.buckets.delete(key);
    this.buckets.set(key, existing);

    if (existing.count >= this.maxRequests) {
      const retryAfterSeconds = Math.max(
        1,
        Math.ceil((existing.resetAtMs - now) / 1000)
      );
      return {
        allowed: false,
        limit: this.maxRequests,
        remaining: 0,
        resetEpochSeconds: Math.ceil(existing.resetAtMs / 1000),
        retryAfterSeconds,
      };
    }

    existing.count += 1;
    return {
      allowed: true,
      limit: this.maxRequests,
      remaining: Math.max(0, this.maxRequests - existing.count),
      resetEpochSeconds: Math.ceil(existing.resetAtMs / 1000),
      retryAfterSeconds: 0,
    };
  }
}

function hashClientAddress(rawValue) {
  let hash = 0x811c9dc5;
  const input = String(rawValue || "unknown");
  for (let i = 0; i < input.length; i += 1) {
    hash ^= input.charCodeAt(i);
    hash = Math.imul(hash, 0x01000193) >>> 0;
  }
  return hash.toString(16).padStart(8, "0");
}

export function deriveRateLimitKey({ provider, request }) {
  const cfIp = request?.headers?.get?.("cf-connecting-ip");
  const forwarded = request?.headers?.get?.("x-forwarded-for");
  const rawIp =
    (cfIp && cfIp.trim()) ||
    (forwarded && forwarded.split(",")[0].trim()) ||
    "unknown";
  return `${provider}:${hashClientAddress(rawIp)}`;
}
