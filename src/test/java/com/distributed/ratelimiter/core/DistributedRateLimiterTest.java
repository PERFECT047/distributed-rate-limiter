package com.distributed.ratelimiter.core;

import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.Jedis;

import static org.junit.Assert.*;

/**
 * Unit tests for DistributedRateLimiter.
 * 
 * Note: These tests assume Redis is running on localhost:6379.
 * Use Docker to run Redis: docker run -d -p 6379:6379 redis:latest
 */
public class DistributedRateLimiterTest {
    
    private JedisPool jedisPool;
    private DistributedRateLimiter rateLimiter;
    private RateLimiterConfig config;

    @Before
    public void setUp() {
        jedisPool = new JedisPool("localhost", 6379);
        config = new RateLimiterConfig(10, 2); // 10 token capacity, 2 tokens/sec
        rateLimiter = new DistributedRateLimiter(jedisPool, config, "test:");
        
        // Clear test data
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.flushAll();
        }
    }

    @After
    public void tearDown() {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.flushAll();
        }
        rateLimiter.close();
    }

    @Test
    public void testFirstRequestAllowed() {
        RateLimiterResponse response = rateLimiter.checkLimit("user1");
        assertTrue("First request should be allowed", response.isAllowed());
        assertEquals("Should have 9 tokens remaining", 9, response.getTokensRemaining());
    }

    @Test
    public void testBurstCapacity() {
        // Should allow up to capacity (10 tokens)
        for (int i = 0; i < 10; i++) {
            RateLimiterResponse response = rateLimiter.checkLimit("user2");
            assertTrue("Request " + (i + 1) + " should be allowed", response.isAllowed());
        }

        // 11th request should be rejected
        RateLimiterResponse response = rateLimiter.checkLimit("user2");
        assertFalse("11th request should be rejected", response.isAllowed());
    }

    @Test
    public void testMultipleTokenConsumption() {
        RateLimiterResponse response1 = rateLimiter.checkLimit("user3", 5);
        assertTrue("Should consume 5 tokens", response1.isAllowed());
        assertEquals("Should have 5 tokens remaining", 5, response1.getTokensRemaining());

        RateLimiterResponse response2 = rateLimiter.checkLimit("user3", 5);
        assertTrue("Should consume remaining 5 tokens", response2.isAllowed());
        assertEquals("Should have 0 tokens remaining", 0, response2.getTokensRemaining());

        RateLimiterResponse response3 = rateLimiter.checkLimit("user3", 1);
        assertFalse("Should reject when no tokens available", response3.isAllowed());
    }

    @Test
    public void testIsolationBetweenUsers() {
        RateLimiterResponse user1Response = rateLimiter.checkLimit("user4");
        RateLimiterResponse user2Response = rateLimiter.checkLimit("user5");

        assertTrue("User 1 request should be allowed", user1Response.isAllowed());
        assertTrue("User 2 request should be allowed", user2Response.isAllowed());
        assertEquals("Each user should have independent buckets", 
            user1Response.getTokensRemaining(), user2Response.getTokensRemaining());
    }

    @Test
    public void testResetFunctionality() {
        // Use up all tokens
        for (int i = 0; i < 10; i++) {
            rateLimiter.checkLimit("user6");
        }

        RateLimiterResponse beforeReset = rateLimiter.checkLimit("user6");
        assertFalse("Request should be rejected", beforeReset.isAllowed());

        // Reset
        rateLimiter.reset("user6");

        RateLimiterResponse afterReset = rateLimiter.checkLimit("user6");
        assertTrue("Request should be allowed after reset", afterReset.isAllowed());
        assertEquals("Should have full capacity after reset", 
            config.getCapacity() - 1, afterReset.getTokensRemaining());
    }

    @Test
    public void testInspectWithoutConsumption() {
        RateLimiterResponse beforeInspect = rateLimiter.inspect("user7");
        long tokensBeforeInspect = beforeInspect.getTokensRemaining();

        // Inspect multiple times (should not affect bucket)
        for (int i = 0; i < 3; i++) {
            RateLimiterResponse inspect = rateLimiter.inspect("user7");
            assertEquals("Inspect should not change token count", 
                tokensBeforeInspect, inspect.getTokensRemaining());
        }

        // Now consume and verify
        RateLimiterResponse consume = rateLimiter.checkLimit("user7");
        assertEquals("After consuming 1 token", 
            tokensBeforeInspect - 1, consume.getTokensRemaining());
    }

    @Test
    public void testRetryAfterCalculation() {
        // Exhaust all tokens
        for (int i = 0; i < 10; i++) {
            rateLimiter.checkLimit("user8");
        }

        RateLimiterResponse response = rateLimiter.checkLimit("user8");
        assertFalse("Request should be rejected", response.isAllowed());
        assertTrue("Retry-After should be positive", response.getRetryAfterSeconds() > 0);
        assertTrue("Retry-After should be less than capacity/refillRate", 
            response.getRetryAfterSeconds() <= (config.getCapacity() / config.getRefillRatePerSecond()));
    }

    @Test
    public void testHighThroughputConfig() {
        RateLimiterConfig highThroughput = RateLimiterConfig.highThroughput();
        assertEquals("Capacity should be 1000", 1000, highThroughput.getCapacity());
        assertEquals("Refill rate should be 100/sec", 100, highThroughput.getRefillRatePerSecond());
    }

    @Test
    public void testPresetConfigs() {
        assertNotNull("Strict config should not be null", RateLimiterConfig.strict());
        assertNotNull("Moderate config should not be null", RateLimiterConfig.moderate());
        assertNotNull("High throughput config should not be null", RateLimiterConfig.highThroughput());

        assertTrue("Strict < Moderate < HighThroughput capacity", 
            RateLimiterConfig.strict().getCapacity() < 
            RateLimiterConfig.moderate().getCapacity() &&
            RateLimiterConfig.moderate().getCapacity() < 
            RateLimiterConfig.highThroughput().getCapacity());
    }
}
