package com.distributed.ratelimiter.core;

import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import com.distributed.ratelimiter.lua.RateLimiterLua;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Distributed Rate Limiter using token bucket algorithm with Redis backend.
 * 
 * Features:
 * - Stateless: All state stored in Redis
 * - Atomic: Lua scripting ensures no race conditions
 * - Sub-millisecond latency: Typical <1ms per check
 * - Horizontally scalable: Multiple application instances supported
 * - Supports burst traffic: Configurable capacity for sudden spikes
 */
public class DistributedRateLimiter {
    private static final Logger logger = LoggerFactory.getLogger(DistributedRateLimiter.class);

    private final JedisPool jedisPool;
    private final RateLimiterConfig config;
    private final String keyPrefix;
    private String luaSha1;

    /**
     * Initialize rate limiter with Redis connection pool and config
     * @param jedisPool Connection pool to Redis
     * @param config Rate limiter configuration
     * @param keyPrefix Prefix for Redis keys (e.g., "rate_limit:")
     */
    public DistributedRateLimiter(JedisPool jedisPool, RateLimiterConfig config, String keyPrefix) {
        this.jedisPool = jedisPool;
        this.config = config;
        this.keyPrefix = keyPrefix;
        this.luaSha1 = null;
        preloadLuaScript();
    }

    public DistributedRateLimiter(JedisPool jedisPool, RateLimiterConfig config) {
        this(jedisPool, config, "rate_limit:");
    }

    /**
     * Pre-load Lua script into Redis cache for optimized execution.
     * Redis caches scripts by SHA1, reducing script size in subsequent calls.
     */
    private void preloadLuaScript() {
        try (Jedis jedis = jedisPool.getResource()) {
            String script = RateLimiterLua.getScript();
            luaSha1 = jedis.scriptLoad(script);
            logger.info("Lua script loaded with SHA1: {}", luaSha1);
        } catch (Exception e) {
            logger.warn("Failed to preload Lua script, will use full script: {}", e.getMessage());
        }
    }

    /**
     * Check rate limit for a given identifier (user ID, IP, etc).
     * Atomically updates bucket state and returns whether request is allowed.
     * 
     * @param identifier Unique identifier (user ID, IP address, etc)
     * @param tokensToConsume Tokens to consume (default 1)
     * @return RateLimiterResponse with allowed status and metadata
     */
    public RateLimiterResponse checkLimit(String identifier, long tokensToConsume) {
        String key = keyPrefix + identifier;
        long now = System.currentTimeMillis();

        try (Jedis jedis = jedisPool.getResource()) {
            List<String> result;

            // Try to use cached script SHA first (faster)
            if (luaSha1 != null) {
                try {
                    @SuppressWarnings("unchecked")
                    List<String> scriptResult = (List<String>) jedis.evalsha(
                        luaSha1,
                        1,
                        key,
                        String.valueOf(now),
                        String.valueOf(config.getCapacity()),
                        String.valueOf(config.getRefillRatePerSecond()),
                        String.valueOf(tokensToConsume)
                    );
                    result = scriptResult;
                } catch (redis.clients.jedis.exceptions.JedisDataException e) {
                    // Script not in cache, load full script
                    logger.debug("Lua script cache miss, loading full script");
                    @SuppressWarnings("unchecked")
                    List<String> scriptResult = (List<String>) jedis.eval(
                        RateLimiterLua.getScript(),
                        1,
                        key,
                        String.valueOf(now),
                        String.valueOf(config.getCapacity()),
                        String.valueOf(config.getRefillRatePerSecond()),
                        String.valueOf(tokensToConsume)
                    );
                    result = scriptResult;
                }
            } else {
                // Fall back to full script
                @SuppressWarnings("unchecked")
                List<String> scriptResult = (List<String>) jedis.eval(
                    RateLimiterLua.getScript(),
                    1,
                    key,
                    String.valueOf(now),
                    String.valueOf(config.getCapacity()),
                    String.valueOf(config.getRefillRatePerSecond()),
                    String.valueOf(tokensToConsume)
                );
                result = scriptResult;
            }

            long allowed = Long.parseLong(result.get(0));
            long tokensRemaining = Long.parseLong(result.get(1));
            long resetAtMillis = Long.parseLong(result.get(2));

            logger.debug("Rate limit check for {}: allowed={}, remaining={}", 
                identifier, allowed == 1, tokensRemaining);

            if (allowed == 1) {
                return RateLimiterResponse.allowed(tokensRemaining, resetAtMillis);
            } else {
                return RateLimiterResponse.rejected(tokensRemaining, resetAtMillis);
            }

        } catch (Exception e) {
            logger.error("Error checking rate limit for {}: {}", identifier, e.getMessage(), e);
            // Fail open: allow request on error to prevent outages
            return RateLimiterResponse.allowed(config.getCapacity(), now + 1000);
        }
    }

    /**
     * Check rate limit consuming 1 token (default).
     */
    public RateLimiterResponse checkLimit(String identifier) {
        return checkLimit(identifier, 1);
    }

    /**
     * Reset rate limiter for specific identifier (clear Redis key).
     * @param identifier Identifier to reset
     */
    public void reset(String identifier) {
        String key = keyPrefix + identifier;
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.del(key);
            logger.info("Rate limiter reset for {}", identifier);
        } catch (Exception e) {
            logger.error("Error resetting rate limiter for {}: {}", identifier, e.getMessage());
        }
    }

    /**
     * Get current bucket state without consuming tokens (read-only).
     */
    public RateLimiterResponse inspect(String identifier) {
        String key = keyPrefix + identifier;
        long now = System.currentTimeMillis();

        try (Jedis jedis = jedisPool.getResource()) {
            List<String> state = jedis.hmget(key, "tokens", "lastRefillTime");
            
            if (state.get(0) == null) {
                return RateLimiterResponse.allowed(config.getCapacity(), now + 1000);
            }

            long tokens = Long.parseLong(state.get(0));
            long lastRefillTime = Long.parseLong(state.get(1));
            
            long elapsedMs = now - lastRefillTime;
            long tokensToAdd = (elapsedMs / 1000) * config.getRefillRatePerSecond();
            tokens = Math.min(config.getCapacity(), tokens + tokensToAdd);

            long tokenDeficit = Math.max(0, config.getCapacity() - tokens);
            long resetAfterMs = Math.round((double) tokenDeficit / config.getRefillRatePerSecond() * 1000);
            long resetAtMillis = now + resetAfterMs;

            return RateLimiterResponse.allowed(tokens, resetAtMillis);

        } catch (Exception e) {
            logger.error("Error inspecting rate limiter for {}: {}", identifier, e.getMessage());
            return RateLimiterResponse.allowed(config.getCapacity(), now + 1000);
        }
    }

    public RateLimiterConfig getConfig() {
        return config;
    }

    public void close() {
        jedisPool.close();
    }
}
