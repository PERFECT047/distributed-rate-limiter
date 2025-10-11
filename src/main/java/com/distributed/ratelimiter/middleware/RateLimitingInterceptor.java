package com.distributed.ratelimiter.middleware;

import com.distributed.ratelimiter.core.DistributedRateLimiter;
import com.distributed.ratelimiter.core.RateLimiterResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Spring Boot HTTP interceptor for automatic rate limiting on all requests.
 * Extracts user identifier from header or IP and enforces rate limit transparently.
 */
@Component
public class RateLimitingInterceptor implements HandlerInterceptor {
    private static final Logger logger = LoggerFactory.getLogger(RateLimitingInterceptor.class);

    private static final String USER_ID_HEADER = "X-User-ID";
    private static final String RATE_LIMIT_HEADER = "X-Rate-Limit-Remaining";
    private static final String RATE_LIMIT_RESET_HEADER = "X-Rate-Limit-Reset";
    private static final String RETRY_AFTER_HEADER = "Retry-After";

    @Autowired
    private DistributedRateLimiter rateLimiter;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String userId = extractUserId(request);
        
        // Skip rate limiting for health checks
        if (request.getRequestURI().contains("/health")) {
            return true;
        }

        RateLimiterResponse rateLimitResponse = rateLimiter.checkLimit(userId);

        // Add rate limit headers to response
        response.setHeader(RATE_LIMIT_HEADER, String.valueOf(rateLimitResponse.getTokensRemaining()));
        response.setHeader(RATE_LIMIT_RESET_HEADER, String.valueOf(rateLimitResponse.getResetAtMillis()));

        if (!rateLimitResponse.isAllowed()) {
            response.setHeader(RETRY_AFTER_HEADER, String.valueOf(rateLimitResponse.getRetryAfterSeconds()));
            response.setStatus(429); // Too Many Requests

            logger.warn("Rate limit exceeded for user: {} (retry after: {}s)", 
                userId, rateLimitResponse.getRetryAfterSeconds());

            try {
                response.getWriter().write("{\"error\":\"Rate limit exceeded\",\"retryAfterSeconds\":" + 
                    rateLimitResponse.getRetryAfterSeconds() + "}");
            } catch (Exception e) {
                logger.error("Error writing response", e);
            }

            return false;
        }

        logger.debug("Request allowed for user: {} (tokens remaining: {})", 
            userId, rateLimitResponse.getTokensRemaining());

        return true;
    }

    /**
     * Extract user identifier from request.
     * Priority: X-User-ID header > Authorization > Client IP
     */
    private String extractUserId(HttpServletRequest request) {
        // Try X-User-ID header
        String userId = request.getHeader(USER_ID_HEADER);
        if (userId != null && !userId.isEmpty()) {
            return "user:" + userId;
        }

        // Try Authorization header (JWT/Bearer token)
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && !authHeader.isEmpty()) {
            return "auth:" + authHeader.hashCode();
        }

        // Fall back to client IP
        String clientIp = getClientIp(request);
        return "ip:" + clientIp;
    }

    /**
     * Get client IP from request, accounting for proxies.
     */
    private String getClientIp(HttpServletRequest request) {
        String[] ipHeaders = {
            "X-Forwarded-For",
            "X-Real-IP",
            "Proxy-Client-IP",
            "WL-Proxy-Client-IP",
            "HTTP_CLIENT_IP",
            "HTTP_X_FORWARDED_FOR"
        };

        for (String header : ipHeaders) {
            String ip = request.getHeader(header);
            if (ip != null && !ip.isEmpty() && !ip.equals("unknown")) {
                return ip.split(",")[0].trim();
            }
        }

        return request.getRemoteAddr();
    }
}
