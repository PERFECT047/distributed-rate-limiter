package com.distributed.ratelimiter.benchmark;

import com.distributed.ratelimiter.core.DistributedRateLimiter;
import com.distributed.ratelimiter.core.RateLimiterConfig;
import com.distributed.ratelimiter.core.RateLimiterResponse;
import redis.clients.jedis.JedisPool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Performance benchmarking for DistributedRateLimiter.
 * Measures latency (p50, p95, p99), throughput, and accuracy.
 */
public class RateLimiterBenchmark {
    private static final Logger logger = LoggerFactory.getLogger(RateLimiterBenchmark.class);

    private final DistributedRateLimiter rateLimiter;
    private final int numThreads;
    private final long requestsPerThread;
    private final String userId;

    public RateLimiterBenchmark(DistributedRateLimiter rateLimiter, int numThreads, long requestsPerThread) {
        this.rateLimiter = rateLimiter;
        this.numThreads = numThreads;
        this.requestsPerThread = requestsPerThread;
        this.userId = "benchmark_user";
    }

    /**
     * Run throughput benchmark (maximum requests per second).
     */
    public BenchmarkResult runThroughputBenchmark() {
        logger.info("Starting throughput benchmark: {} threads, {} requests each", 
            numThreads, requestsPerThread);

        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        List<Future<ThreadResult>> futures = new ArrayList<>();
        AtomicLong totalRequests = new AtomicLong(0);
        AtomicLong totalAllowed = new AtomicLong(0);
        AtomicLong totalRejected = new AtomicLong(0);

        long startTime = System.currentTimeMillis();

        // Submit tasks
        for (int i = 0; i < numThreads; i++) {
            futures.add(executor.submit(() -> {
                List<Long> latencies = new ArrayList<>();
                long allowed = 0;
                long rejected = 0;

                for (long j = 0; j < requestsPerThread; j++) {
                    long reqStart = System.nanoTime();
                    RateLimiterResponse response = rateLimiter.checkLimit(userId);
                    long reqEnd = System.nanoTime();

                    latencies.add((reqEnd - reqStart) / 1000); // Convert to microseconds
                    totalRequests.incrementAndGet();

                    if (response.isAllowed()) {
                        allowed++;
                    } else {
                        rejected++;
                    }
                }

                totalAllowed.addAndGet(allowed);
                totalRejected.addAndGet(rejected);
                return new ThreadResult(latencies, allowed, rejected);
            }));
        }

        // Collect results
        List<Long> allLatencies = new ArrayList<>();
        long totalAllowedRequests = 0;
        long totalRejectedRequests = 0;

        try {
            for (Future<ThreadResult> future : futures) {
                ThreadResult result = future.get();
                allLatencies.addAll(result.latencies);
                totalAllowedRequests += result.allowed;
                totalRejectedRequests += result.rejected;
            }
        } catch (Exception e) {
            logger.error("Error collecting benchmark results", e);
        }

        long endTime = System.currentTimeMillis();
        executor.shutdown();

        long totalTimeMs = endTime - startTime;
        long throughput = (totalRequests.get() * 1000) / Math.max(1, totalTimeMs);
        
        return new BenchmarkResult(
            allLatencies,
            throughput,
            totalAllowedRequests,
            totalRejectedRequests,
            totalTimeMs
        );
    }

    /**
     * Run latency benchmark (measure response time distribution).
     */
    public BenchmarkResult runLatencyBenchmark() {
        logger.info("Starting latency benchmark: warming up...");

        // Warmup
        for (int i = 0; i < 1000; i++) {
            rateLimiter.checkLimit(userId + "_warmup");
        }

        logger.info("Warmup complete, measuring latencies...");
        List<Long> latencies = new ArrayList<>();

        for (long i = 0; i < requestsPerThread; i++) {
            long start = System.nanoTime();
            rateLimiter.checkLimit(userId + "_latency");
            long end = System.nanoTime();

            latencies.add((end - start) / 1000); // Convert to microseconds
        }

        long throughput = (requestsPerThread * 1_000_000) / latencies.stream().mapToLong(Long::longValue).sum();

        return new BenchmarkResult(
            latencies,
            throughput,
            requestsPerThread,
            0,
            requestsPerThread
        );
    }

    /**
     * Run accuracy benchmark (verify rate limiting correctness).
     */
    public AccuracyResult runAccuracyBenchmark() {
        logger.info("Starting accuracy benchmark...");

        RateLimiterConfig config = rateLimiter.getConfig();
        long capacity = config.getCapacity();
        long refillRate = config.getRefillRatePerSecond();

        // Reset user
        rateLimiter.reset("accuracy_test");

        // Test 1: Consume all tokens
        long allowedInBurst = 0;
        for (int i = 0; i < capacity + 100; i++) {
            RateLimiterResponse response = rateLimiter.checkLimit("accuracy_test");
            if (response.isAllowed()) {
                allowedInBurst++;
            } else {
                break;
            }
        }

        logger.info("Burst test: allowed {} requests (expected {})", allowedInBurst, capacity);
        boolean burstAccurate = allowedInBurst == capacity;

        // Test 2: Verify isolation between users
        rateLimiter.reset("user_a");
        rateLimiter.reset("user_b");

        for (int i = 0; i < capacity; i++) {
            rateLimiter.checkLimit("user_a");
        }

        RateLimiterResponse userBResponse = rateLimiter.checkLimit("user_b");
        boolean isolationAccurate = userBResponse.isAllowed();

        logger.info("Isolation test: user_b allowed after user_a exhausted = {}", isolationAccurate);

        return new AccuracyResult(burstAccurate, isolationAccurate, allowedInBurst, capacity);
    }

    /**
     * Statistics helper class.
     */
    public static class Stats {
        public long min;
        public long max;
        public double mean;
        public long p50;
        public long p95;
        public long p99;

        public Stats(List<Long> values) {
            if (values.isEmpty()) {
                return;
            }

            values.sort(Long::compareTo);

            min = values.get(0);
            max = values.get(values.size() - 1);
            mean = values.stream().mapToLong(Long::longValue).average().orElse(0);

            int size = values.size();
            p50 = values.get((int) (size * 0.50));
            p95 = values.get((int) (size * 0.95));
            p99 = values.get((int) (size * 0.99));
        }

        @Override
        public String toString() {
            return String.format(
                "Min: %dµs | Max: %dµs | Mean: %.2fµs | P50: %dµs | P95: %dµs | P99: %dµs",
                min, max, mean, p50, p95, p99
            );
        }
    }

    /**
     * Result container for benchmark runs.
     */
    public static class BenchmarkResult {
        public List<Long> latencies;
        public Stats stats;
        public long throughput;
        public long allowedRequests;
        public long rejectedRequests;
        public long durationMs;

        public BenchmarkResult(List<Long> latencies, long throughput, 
                             long allowedRequests, long rejectedRequests, long durationMs) {
            this.latencies = latencies;
            this.stats = new Stats(latencies);
            this.throughput = throughput;
            this.allowedRequests = allowedRequests;
            this.rejectedRequests = rejectedRequests;
            this.durationMs = durationMs;
        }

        @Override
        public String toString() {
            return String.format(
                "\n=== BENCHMARK RESULTS ===\n" +
                "Duration: %dms\n" +
                "Total Requests: %d\n" +
                "Allowed: %d | Rejected: %d\n" +
                "Throughput: %d req/sec\n" +
                "Latency Statistics (µs):\n  %s\n",
                durationMs,
                latencies.size(),
                allowedRequests,
                rejectedRequests,
                throughput,
                stats
            );
        }
    }

    /**
     * Accuracy test results.
     */
    public static class AccuracyResult {
        public boolean burstAccurate;
        public boolean isolationAccurate;
        public long allowedInBurst;
        public long expectedCapacity;

        public AccuracyResult(boolean burstAccurate, boolean isolationAccurate,
                            long allowedInBurst, long expectedCapacity) {
            this.burstAccurate = burstAccurate;
            this.isolationAccurate = isolationAccurate;
            this.allowedInBurst = allowedInBurst;
            this.expectedCapacity = expectedCapacity;
        }

        @Override
        public String toString() {
            return String.format(
                "\n=== ACCURACY TEST RESULTS ===\n" +
                "Burst Capacity Accurate: %s (allowed: %d, expected: %d)\n" +
                "User Isolation Accurate: %s\n" +
                "All Tests Passed: %s\n",
                burstAccurate,
                allowedInBurst,
                expectedCapacity,
                isolationAccurate,
                burstAccurate && isolationAccurate
            );
        }
    }

    /**
     * Thread result container.
     */
    private static class ThreadResult {
        List<Long> latencies;
        long allowed;
        long rejected;

        ThreadResult(List<Long> latencies, long allowed, long rejected) {
            this.latencies = latencies;
            this.allowed = allowed;
            this.rejected = rejected;
        }
    }

    /**
     * Main method to run benchmarks.
     */
    public static void main(String[] args) {
        JedisPool jedisPool = new JedisPool("localhost", 6379);
        
        try {
            RateLimiterConfig config = RateLimiterConfig.highThroughput();
            DistributedRateLimiter rateLimiter = new DistributedRateLimiter(jedisPool, config);

            RateLimiterBenchmark benchmark = new RateLimiterBenchmark(
                rateLimiter,
                8,              // 8 threads
                10000           // 10k requests per thread
            );

            // Run benchmarks
            System.out.println("\n========== THROUGHPUT BENCHMARK ==========");
            BenchmarkResult throughputResult = benchmark.runThroughputBenchmark();
            System.out.println(throughputResult);

            System.out.println("\n========== LATENCY BENCHMARK ==========");
            BenchmarkResult latencyResult = benchmark.runLatencyBenchmark();
            System.out.println(latencyResult);

            System.out.println("\n========== ACCURACY BENCHMARK ==========");
            AccuracyResult accuracyResult = benchmark.runAccuracyBenchmark();
            System.out.println(accuracyResult);

            rateLimiter.close();
        } finally {
            jedisPool.close();
        }
    }
}
