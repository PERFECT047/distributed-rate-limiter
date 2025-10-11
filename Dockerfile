FROM eclipse-temurin:25-jdk-noble AS builder

WORKDIR /app
COPY pom.xml .
COPY src ./src

RUN apt-get update && apt-get install -y maven && rm -rf /var/lib/apt/lists/* && \
    mvn clean package -DskipTests

FROM eclipse-temurin:25-jre-noble

WORKDIR /app

# Copy JAR from builder stage
COPY --from=builder /app/target/distributed-rate-limiter-*.jar app.jar

# Install curl for health check
RUN apt-get update && apt-get install -y curl && rm -rf /var/lib/apt/lists/*

# Health check
HEALTHCHECK --interval=10s --timeout=5s --retries=3 \
  CMD curl -f http://localhost:8080/api/v1/health || exit 1

EXPOSE 8080

# Set environment variables with defaults
ENV REDIS_HOST=localhost
ENV REDIS_PORT=6379
ENV RATELIMITER_CAPACITY=1000
ENV RATELIMITER_REFILLRATE=100
ENV JAVA_OPTS="-XX:+UseG1GC -XX:MaxRAMPercentage=75.0"

# Run the application with environment variables
CMD ["java", \
     "-Dredis.host=${REDIS_HOST}", \
     "-Dredis.port=${REDIS_PORT}", \
     "-Dratelimiter.capacity=${RATELIMITER_CAPACITY}", \
     "-Dratelimiter.refillRatePerSecond=${RATELIMITER_REFILLRATE}", \
     "${JAVA_OPTS}", \
     "-jar", "app.jar"]
