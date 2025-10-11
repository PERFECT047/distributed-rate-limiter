#!/bin/bash

# Load testing script for Distributed Rate Limiter
# Tests the application under realistic load scenarios

set -e

BASE_URL="http://localhost:8080/api/v1"
NUM_USERS=100
REQUESTS_PER_USER=100
CONCURRENT_REQUESTS=50

echo "=========================================="
echo "Distributed Rate Limiter - Load Test"
echo "=========================================="
echo "Base URL: $BASE_URL"
echo "Number of Users: $NUM_USERS"
echo "Requests per User: $REQUESTS_PER_USER"
echo "Concurrent Requests: $CONCURRENT_REQUESTS"
echo ""

# Function to test a single user
test_user() {
    local user_id=$1
    local allowed=0
    local rejected=0
    local total_time=0

    for i in $(seq 1 $REQUESTS_PER_USER); do
        start_time=$(date +%s%N)
        
        response=$(curl -s -w "\n%{http_code}" \
            -H "X-User-ID: user_$user_id" \
            "$BASE_URL/protected-resource?userId=user_$user_id")
        
        http_code=$(echo "$response" | tail -n1)
        end_time=$(date +%s%N)
        
        response_time=$(( (end_time - start_time) / 1000000 ))
        total_time=$((total_time + response_time))

        if [ "$http_code" -eq 200 ]; then
            ((allowed++))
        elif [ "$http_code" -eq 429 ]; then
            ((rejected++))
        fi
    done

    avg_time=$((total_time / REQUESTS_PER_USER))
    echo "User $user_id: Allowed=$allowed, Rejected=$rejected, Avg Time=${avg_time}ms"
}

# Export function for parallel execution
export -f test_user
export BASE_URL
export REQUESTS_PER_USER

echo "Starting load test..."
echo ""

# Run tests in parallel
seq 1 $NUM_USERS | xargs -P $CONCURRENT_REQUESTS -I {} bash -c 'test_user "$@"' _ {}

echo ""
echo "=========================================="
echo "Load test completed!"
echo "=========================================="

# Show rate limit status for a sample user
echo ""
echo "Checking rate limit status for user_1..."
curl -s -H "X-User-ID: user_1" "$BASE_URL/rate-limit-status?userId=user_1" | jq .

echo ""
echo "Test completed successfully!"
