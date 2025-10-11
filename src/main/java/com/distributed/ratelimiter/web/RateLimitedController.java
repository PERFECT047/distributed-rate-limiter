package com.distributed.ratelimiter.web;

import com.distributed.ratelimiter.core.DistributedRateLimiter;
import com.distributed.ratelimiter.core.RateLimiterResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

/**
 * REST API endpoints demonstrating rate-limited request handling.
 */
@RestController
@RequestMapping("/api/v1")
public class RateLimitedController {
    private static final Logger logger = LoggerFactory.getLogger(RateLimitedController.class);

    @Autowired
    private DistributedRateLimiter rateLimiter;

    /**
     * Example protected endpoint with rate limiting.
     * Rate limit key: "user:{userId}" or "ip:{clientIp}"
     */
    @GetMapping("/protected-resource")
    public ResponseEntity<?> getProtectedResource(
            @RequestParam String userId,
            @RequestHeader(value = "X-Forwarded-For", required = false) String clientIp) {

        String rateLimitKey = "user:" + userId;
        RateLimiterResponse response = rateLimiter.checkLimit(rateLimitKey);

        if (!response.isAllowed()) {
            Map<String, Object> error = new HashMap<>();
            error.put("error", "Rate limit exceeded");
            error.put("retryAfterSeconds", response.getRetryAfterSeconds());
            error.put("tokensRemaining", response.getTokensRemaining());

            return ResponseEntity
                    .status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", String.valueOf(response.getRetryAfterSeconds()))
                    .body(error);
        }

        Map<String, Object> data = new HashMap<>();
        data.put("message", "Request allowed");
        data.put("userId", userId);
        data.put("tokensRemaining", response.getTokensRemaining());
        data.put("resetAt", response.getResetAtMillis());

        return ResponseEntity.ok(data);
    }

    /**
     * Endpoint to check current rate limit status without consuming tokens.
     */
    @GetMapping("/rate-limit-status")
    public ResponseEntity<?> getRateLimitStatus(@RequestParam String userId) {
        RateLimiterResponse response = rateLimiter.inspect("user:" + userId);

        Map<String, Object> status = new HashMap<>();
        status.put("userId", userId);
        status.put("tokensRemaining", response.getTokensRemaining());
        status.put("resetAt", response.getResetAtMillis());
        status.put("resetInSeconds", (response.getResetAtMillis() - System.currentTimeMillis()) / 1000);
        status.put("capacity", rateLimiter.getConfig().getCapacity());
        status.put("refillRatePerSecond", rateLimiter.getConfig().getRefillRatePerSecond());

        return ResponseEntity.ok(status);
    }

    /**
     * Endpoint to reset rate limiter for a user (admin only).
     */
    @PostMapping("/admin/reset-limit")
    public ResponseEntity<?> resetRateLimit(@RequestParam String userId) {
        rateLimiter.reset("user:" + userId);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "Rate limiter reset for user");
        response.put("userId", userId);

        return ResponseEntity.ok(response);
    }

    /**
     * Health check endpoint.
     */
    @GetMapping("/health")
    public ResponseEntity<?> health() {
        Map<String, String> status = new HashMap<>();
        status.put("status", "healthy");
        status.put("service", "distributed-rate-limiter");
        return ResponseEntity.ok(status);
    }
}
