package com.distributed.ratelimiter.core;

import java.time.Instant;

/**
 * Represents the result of a rate limit check operation.
 * Contains information about whether the request is allowed and token availability.
 */
public class RateLimiterResponse {
    private final boolean allowed;
    private final long tokensRemaining;
    private final long resetAtMillis;
    private final int retryAfterSeconds;

    public RateLimiterResponse(boolean allowed, long tokensRemaining, long resetAtMillis, int retryAfterSeconds) {
        this.allowed = allowed;
        this.tokensRemaining = tokensRemaining;
        this.resetAtMillis = resetAtMillis;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public static RateLimiterResponse allowed(long tokensRemaining, long resetAtMillis) {
        return new RateLimiterResponse(true, tokensRemaining, resetAtMillis, 0);
    }

    public static RateLimiterResponse rejected(long tokensRemaining, long resetAtMillis) {
        long nowMillis = System.currentTimeMillis();
        int retryAfter = (int) Math.max(1, (resetAtMillis - nowMillis) / 1000);
        return new RateLimiterResponse(false, tokensRemaining, resetAtMillis, retryAfter);
    }

    public boolean isAllowed() {
        return allowed;
    }

    public long getTokensRemaining() {
        return tokensRemaining;
    }

    public long getResetAtMillis() {
        return resetAtMillis;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    @Override
    public String toString() {
        return "RateLimiterResponse{" +
                "allowed=" + allowed +
                ", tokensRemaining=" + tokensRemaining +
                ", resetAtMillis=" + resetAtMillis +
                ", retryAfterSeconds=" + retryAfterSeconds +
                '}';
    }
}
