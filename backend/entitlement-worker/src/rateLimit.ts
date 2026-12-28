/**
 * Lightweight per-client sliding-window rate limiter for Cloudflare Workers.
 * Returns `allowed: false` when a client exceeds `maxRequests` within `windowMs`.
 */
export class SlidingWindowRateLimiter {
  private readonly maxRequests: number;
  private readonly windowMs: number;
  private readonly buckets: Map<string, number[]> = new Map();

  constructor(maxRequests: number = 30, windowMs: number = 60_000) {
    this.maxRequests = maxRequests;
    this.windowMs = windowMs;
  }

  check(clientKey: string, nowMs: number = Date.now()): { allowed: boolean; retryAfterSeconds: number } {
    const key = clientKey || "anonymous";
    const cutoff = nowMs - this.windowMs;
    const existing = this.buckets.get(key) ?? [];
    const active = existing.filter((ts) => ts > cutoff);

    if (active.length >= this.maxRequests) {
      const oldest = active[0];
      const retryMs = Math.max(0, oldest + this.windowMs - nowMs);
      this.buckets.set(key, active);
      return {
        allowed: false,
        retryAfterSeconds: Math.max(1, Math.ceil(retryMs / 1000))
      };
    }

    active.push(nowMs);
    this.buckets.set(key, active);

    // Opportunistically bound map growth on long-lived isolates.
    if (this.buckets.size > 5_000) {
      for (const [k, list] of this.buckets.entries()) {
        if (list.every((ts) => ts <= cutoff)) {
          this.buckets.delete(k);
        }
      }
    }
    return { allowed: true, retryAfterSeconds: 0 };
  }
}
