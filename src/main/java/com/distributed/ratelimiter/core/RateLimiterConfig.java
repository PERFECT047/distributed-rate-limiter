package com.distributed.ratelimiter.core;

/**
 * Configuration for token bucket rate limiter.
 * Defines capacity (max tokens), refill rate, and time window.
 */
public class RateLimiterConfig {
    private final long capacity;           // Max tokens in bucket
    private final long refillRatePerSecond; // Tokens added per second
    private final long windowSizeMillis;   // Time window for refill

    /**
     * Create rate limiter configuration
     * @param capacity Maximum tokens (burst capacity)
     * @param refillRatePerSecond Tokens refilled per second
     */
    public RateLimiterConfig(long capacity, long refillRatePerSecond) {
        this.capacity = capacity;
        this.refillRatePerSecond = refillRatePerSecond;
        this.windowSizeMillis = 1000; // 1 second window
    }

    public RateLimiterConfig(long capacity, long refillRatePerSecond, long windowSizeMillis) {
        this.capacity = capacity;
        this.refillRatePerSecond = refillRatePerSecond;
        this.windowSizeMillis = windowSizeMillis;
    }

    public long getCapacity() {
        return capacity;
    }

    public long getRefillRatePerSecond() {
        return refillRatePerSecond;
    }

    public long getWindowSizeMillis() {
        return windowSizeMillis;
    }

    /**
     * Create preset config for high-throughput API (100 req/s, 1000 burst)
     */
    public static RateLimiterConfig highThroughput() {
        return new RateLimiterConfig(1000, 100);
    }

    /**
     * Create preset config for moderate usage (10 req/s, 100 burst)
     */
    public static RateLimiterConfig moderate() {
        return new RateLimiterConfig(100, 10);
    }

    /**
     * Create preset config for strict limiting (1 req/s, 10 burst)
     */
    public static RateLimiterConfig strict() {
        return new RateLimiterConfig(10, 1);
    }

    @Override
    public String toString() {
        return "RateLimiterConfig{" +
                "capacity=" + capacity +
                ", refillRatePerSecond=" + refillRatePerSecond +
                ", windowSizeMillis=" + windowSizeMillis +
                '}';
    }
}
