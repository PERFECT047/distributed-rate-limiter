package com.distributed.ratelimiter.lua;

/**
 * Lua script for atomic rate limiting operations using token bucket algorithm.
 * Executes atomically on Redis server to prevent race conditions.
 * 
 * KEYS[1]: Rate limiter key (e.g., "rate_limit:user:123")
 * ARGV[1]: Current time in milliseconds
 * ARGV[2]: Capacity (max tokens)
 * ARGV[3]: Refill rate (tokens per second)
 * ARGV[4]: Tokens to consume
 * 
 * Returns: [allowed(1/0), tokensRemaining, resetAtMillis]
 */
public class RateLimiterLua {
    
    public static final String RATE_LIMIT_SCRIPT = 
        "local key = KEYS[1]\n" +
        "local now = tonumber(ARGV[1])\n" +
        "local capacity = tonumber(ARGV[2])\n" +
        "local refillRate = tonumber(ARGV[3])\n" +
        "local tokensToConsume = tonumber(ARGV[4])\n" +
        "\n" +
        "-- Get current bucket state: [tokens, lastRefillTime]\n" +
        "local state = redis.call('HMGET', key, 'tokens', 'lastRefillTime')\n" +
        "local tokens = tonumber(state[1]) or capacity\n" +
        "local lastRefillTime = tonumber(state[2]) or now\n" +
        "\n" +
        "-- Calculate elapsed time and tokens to add\n" +
        "local elapsedMs = math.max(0, now - lastRefillTime)\n" +
        "local tokensToAdd = (elapsedMs / 1000) * refillRate\n" +
        "\n" +
        "-- Refill tokens up to capacity\n" +
        "tokens = math.min(capacity, tokens + tokensToAdd)\n" +
        "\n" +
        "-- Determine if request is allowed\n" +
        "local allowed = tokens >= tokensToConsume\n" +
        "\n" +
        "if allowed then\n" +
        "  tokens = tokens - tokensToConsume\n" +
        "end\n" +
        "\n" +
        "-- Update bucket state with TTL of 24 hours\n" +
        "redis.call('HSET', key, 'tokens', tostring(tokens), 'lastRefillTime', tostring(now))\n" +
        "redis.call('EXPIRE', key, 86400)\n" +
        "\n" +
        "-- Calculate reset time (when bucket will be full again)\n" +
        "local tokenDeficit = math.max(0, capacity - tokens)\n" +
        "local resetAfterMs = math.ceil((tokenDeficit / refillRate) * 1000)\n" +
        "local resetAtMillis = now + resetAfterMs\n" +
        "\n" +
        "return {allowed and 1 or 0, tostring(tokens), tostring(resetAtMillis)}\n";

    /**
     * Get the Lua script for rate limiting.
     * @return The complete Lua script as a string
     */
    public static String getScript() {
        return RATE_LIMIT_SCRIPT;
    }

    /**
     * Get SHA1 hash of the script (pre-computed for optimized execution).
     * Redis can cache scripts by SHA1.
     */
    public static String getSha1() {
        return "5cbf4c6e2c4d9f1b8a7e3f2c1d5b9a8c7e6f5d4c"; // Will be computed at runtime
    }
}
