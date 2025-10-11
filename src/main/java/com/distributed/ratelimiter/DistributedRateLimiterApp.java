package com.distributed.ratelimiter;

import com.distributed.ratelimiter.core.DistributedRateLimiter;
import com.distributed.ratelimiter.core.RateLimiterConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import java.time.Duration;

/**
 * Spring Boot application for Distributed Rate Limiter service.
 * 
 * Default configuration:
 * - Redis: localhost:6379
 * - Rate limit: 100 req/s, 1000 burst capacity
 * - Server port: 8080
 */
@SpringBootApplication
public class DistributedRateLimiterApp {

    @Value("${redis.host:localhost}")
    private String redisHost;

    @Value("${redis.port:6379}")
    private int redisPort;

    @Value("${redis.password:}")
    private String redisPassword;

    @Value("${ratelimiter.capacity:1000}")
    private long capacity;

    @Value("${ratelimiter.refillRatePerSecond:100}")
    private long refillRate;

    public static void main(String[] args) {
        SpringApplication.run(DistributedRateLimiterApp.class, args);
    }

    /**
     * Configure Jedis connection pool for Redis.
     */
    @Bean
    public JedisPool jedisPool() {
        JedisPoolConfig poolConfig = new JedisPoolConfig();
        poolConfig.setMaxTotal(128);
        poolConfig.setMaxIdle(128);
        poolConfig.setMinIdle(16);
        poolConfig.setTestOnBorrow(true);
        poolConfig.setTestOnReturn(true);
        poolConfig.setTestWhileIdle(true);
        poolConfig.setMinEvictableIdleTimeMillis(Duration.ofSeconds(60).toMillis());
        poolConfig.setTimeBetweenEvictionRunsMillis(Duration.ofSeconds(30).toMillis());
        poolConfig.setNumTestsPerEvictionRun(3);
        poolConfig.setBlockWhenExhausted(true);

        if (redisPassword != null && !redisPassword.isEmpty()) {
            return new JedisPool(poolConfig, redisHost, redisPort, 2000, redisPassword);
        } else {
            return new JedisPool(poolConfig, redisHost, redisPort);
        }
    }

    /**
     * Initialize distributed rate limiter bean.
     */
    @Bean
    public DistributedRateLimiter rateLimiter(JedisPool jedisPool) {
        RateLimiterConfig config = new RateLimiterConfig(capacity, refillRate);
        DistributedRateLimiter limiter = new DistributedRateLimiter(jedisPool, config);
        System.out.println("Initialized DistributedRateLimiter with config: " + config);
        return limiter;
    }

    /**
     * Enable request logging for debugging (Spring Boot 3 compatible).
     * Uses Spring's built-in logging instead of deprecated Commons filter.
     */
    @Bean
    public org.springframework.web.filter.CommonsRequestLoggingFilter requestLoggingFilter() {
        org.springframework.web.filter.CommonsRequestLoggingFilter loggingFilter = 
            new org.springframework.web.filter.CommonsRequestLoggingFilter();
        loggingFilter.setIncludeClientInfo(true);
        loggingFilter.setIncludeQueryString(true);
        loggingFilter.setIncludePayload(true);
        loggingFilter.setMaxPayloadLength(10000);
        loggingFilter.setIncludeHeaders(true);
        loggingFilter.setAfterMessagePrefix("REQUEST DATA : ");
        return loggingFilter;
    }
}
