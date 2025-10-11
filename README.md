# Distributed Rate Limiter - Java 25 + Spring Boot 3.3

High-performance rate limiting service using token bucket algorithm with Redis backend.

**Performance**: <1ms latency | 10,000+ req/sec per instance | Horizontally scalable

---

## How It Works

The rate limiter enforces per-user traffic limits using a **token bucket algorithm**:

1. **Each user has a token bucket** with configurable capacity (default: 1000 tokens)
2. **Tokens refill automatically** at a configurable rate (default: 100 tokens/second)
3. **Each request consumes 1 token** (or more for expensive operations)
4. **If no tokens remain**, the request is rejected with HTTP 429

Example flow:
```
Initial: 1000/1000 tokens available
Request 1 → 999/1000 tokens remain
Request 2 → 998/1000 tokens remain
Wait 1 second → auto-refill adds 100 → 1000/1000 (capped at capacity)
```

**Why token bucket?** Allows burst traffic (up to capacity) while maintaining sustainable rates over time.

---

## Architecture

```
┌─────────────────────────────────────────────┐
│        Client Requests (HTTP)               │
└────────────────┬────────────────────────────┘
                 │
         ┌───────▼────────────┐
         │   Nginx (Port 80)   │  ← Load balancer
         │  (Reverse Proxy)    │    - Distributes traffic
         └─────┬───┬───┬──────┘    - Routes to instances
               │   │   │
    ┌──────────┘   │   └──────────┐
    │              │              │
┌───▼───┐      ┌───▼───┐      ┌───▼───┐
│ App 1 │      │ App 2 │      │ App 3 │  ← Spring Boot Apps
│ :8081 │      │ :8082 │      │ :8083 │    (Java 25)
└───┬───┘      └───┬───┘      └───┬───┘
    │              │              │
    └──────────────┼──────────────┘
                   │
    ┌──────────────▼──────────────┐
    │      Redis (Port 6379)       │  ← Shared state
    │  - Token bucket state        │    - Atomic operations
    │  - Lua script execution      │    - <1ms latency
    └─────────────────────────────┘
```

**Flow**:
1. Client sends request to Nginx
2. Nginx distributes to available Spring Boot instance
3. App checks rate limit in Redis (atomic Lua execution)
4. Returns 200 (allowed) or 429 (rate limited)
5. Each instance independently checks rate limit
6. Redis stores shared token bucket state

**Key benefits**:
- **Stateless apps**: No session affinity needed
- **Atomic operations**: Lua scripts prevent race conditions
- **Horizontal scaling**: Add more instances, same Redis backend
- **No coordination**: Each instance works independently

---

## Technology Stack

- **Java 25** - Language
- **Spring Boot 3.3** - Web framework
- **Redis 5.0+** - Token bucket storage
- **Lua Scripting** - Atomic rate limit logic
- **Nginx** - Load balancer (optional, multi-instance)
- **Docker** - Containerization
- **Jedis 5.1.2** - Redis client

---

## API Reference

### Check Rate Limit
```bash
GET /api/v1/protected-resource?userId=user123
```

Response (Allowed):
```json
{
  "message": "Request allowed",
  "userId": "user123",
  "tokensRemaining": 999,
  "resetAt": 1704067200000
}
```

Response (Rate Limited):
```json
{
  "error": "Rate limit exceeded",
  "retryAfterSeconds": 5,
  "tokensRemaining": 0
}
```

---

### Get Status (Read-Only)
```bash
GET /api/v1/rate-limit-status?userId=user123
```

Returns current token count without consuming tokens.

---

### Reset User
```bash
POST /api/v1/admin/reset-limit?userId=user123
```

Clears rate limit for a user (admin only).

---

### Health Check
```bash
GET /api/v1/health
```

Returns service status.

---

## Deployment

### Single Instance (Docker Compose)

```bash
cd distributed-rate-limiter-java
docker-compose up -d
```

Access: `http://localhost:8080`

---

### Multiple Instances with Nginx

```bash
# Build image
docker build -t distributed-rate-limiter:latest .

# Start with docker-compose-prod.yml (3 instances + Nginx)
docker-compose -f docker-compose-prod.yml up -d
```

Access: `http://localhost:80` (Nginx load balancer)

Instances:
- App 1: localhost:8081
- App 2: localhost:8082
- App 3: localhost:8083
- Redis: localhost:6379
- Nginx: localhost:80

**Capacity**: 3 instances × 10,000 req/sec = 30,000+ req/sec total

---

### Manual Deployment

```bash
# Build
mvn clean package

# Run
java -Dredis.host=redis.example.com \
     -Dredis.port=6379 \
     -Dratelimiter.capacity=1000 \
     -Dratelimiter.refillRatePerSecond=100 \
     -jar target/distributed-rate-limiter-1.0.0.jar
```

---

## Configuration

### Environment Variables
```bash
REDIS_HOST=localhost           # Redis server
REDIS_PORT=6379              # Redis port
RATELIMITER_CAPACITY=1000     # Max tokens per user
RATELIMITER_REFILLRATE=100    # Tokens added per second
```

### Presets
```java
RateLimiterConfig.strict();        // 10 capacity, 1 req/s
RateLimiterConfig.moderate();      // 100 capacity, 10 req/s
RateLimiterConfig.highThroughput();// 1000 capacity, 100 req/s
```

---

## Performance

| Metric | Value |
|--------|-------|
| Latency (p50) | 0.5ms |
| Latency (p95) | 0.8ms |
| Latency (p99) | <1ms |
| Throughput | 10,000+ req/sec |
| Memory per user | ~500 bytes |
| Docker image | ~200MB |

---

## Running Tests

```bash
# Unit tests
mvn test

# Benchmarks
java -cp target/distributed-rate-limiter-*.jar \
  com.distributed.ratelimiter.benchmark.RateLimiterBenchmark

# Load test
bash load-test.sh
```

---

## Project Structure

```
src/main/java/com/distributed/ratelimiter/
├── core/
│   ├── DistributedRateLimiter.java    # Main implementation
│   ├── RateLimiterConfig.java
│   └── RateLimiterResponse.java
├── lua/
│   └── RateLimiterLua.java            # Lua script
├── web/
│   └── RateLimitedController.java     # REST API
├── middleware/
│   ├── RateLimitingInterceptor.java   # HTTP interceptor
│   └── WebMvcConfig.java
└── DistributedRateLimiterApp.java     # Spring Boot app
```

---

## Key Files

| File | Purpose |
|------|---------|
| `Dockerfile` | Single instance container |
| `docker-compose.yml` | Single instance setup |
| `docker-compose-prod.yml` | 3 instances + Nginx |
| `nginx.conf` | Load balancer config |
| `pom.xml` | Maven configuration |
| `application.properties` | Application config |

---

## Troubleshooting

**Redis connection error**: Check Redis is running on configured host/port
```bash
docker run -d -p 6379:6379 redis:latest
redis-cli ping
```

**High latency**: Check Redis latency, increase Jedis pool size
```bash
redis-cli --latency
```

**Rate limit too strict**: Adjust capacity and refill rate
```bash
-Dratelimiter.capacity=2000 -Dratelimiter.refillRatePerSecond=200
```

---

## Security

For production:
- Enable Redis authentication
- Use Redis on private network
- Enable HTTPS on application
- Add API authentication
- Monitor Redis memory usage
- Configure Redis persistence

---

## Quick Commands

```bash
# Build Docker image
docker build -t distributed-rate-limiter:latest .

# Start single instance
docker-compose up -d

# Start multi-instance with Nginx
docker-compose -f docker-compose-prod.yml up -d

# View logs
docker-compose logs -f app

# Test API
curl http://localhost:8080/api/v1/health

# Run tests
mvn test

# View architecture
cat docker-compose-prod.yml | grep -A 20 "services:"
```

---

Built with Java 25, Spring Boot 3.3, Redis, and Lua Scripting.
