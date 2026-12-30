/** An in-memory token bucket per key. */
export class RateLimiter {
  readonly #buckets = new Map<string, { tokens: number; updated: number }>();
  readonly #burst: number;
  readonly #perMs: number;
  readonly #clock: () => number;

  constructor(burst: number, perSecond: number, clock: () => number = Date.now) {
    this.#burst = burst;
    this.#perMs = perSecond / 1000;
    this.#clock = clock;
  }

  allow(key: string): boolean {
    const now = this.#clock();
    if (this.#buckets.size > 10_000) this.#dropFull(now);
    const bucket = this.#buckets.get(key);
    const tokens = bucket ? this.#refilled(bucket, now) : this.#burst;
    const allowed = tokens >= 1;
    this.#buckets.set(key, { tokens: allowed ? tokens - 1 : tokens, updated: now });
    return allowed;
  }

  #refilled(bucket: { tokens: number; updated: number }, now: number): number {
    return Math.min(this.#burst, bucket.tokens + Math.max(0, now - bucket.updated) * this.#perMs);
  }

  #dropFull(now: number): void {
    for (const [key, bucket] of this.#buckets) {
      if (this.#refilled(bucket, now) >= this.#burst) this.#buckets.delete(key);
    }
  }
}
