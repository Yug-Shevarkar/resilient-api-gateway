package com.yug.gateway.filter;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Mono;

@Component
public class TokenBucketRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(TokenBucketRateLimiter.class);

    private static final String LUA = """
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refill_per_sec = tonumber(ARGV[2])
            local requested = tonumber(ARGV[3])

            local t = redis.call('TIME')
            local now_ms = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)

            local data = redis.call('HMGET', key, 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local ts = tonumber(data[2])
            if tokens == nil then
              tokens = capacity
              ts = now_ms
            end

            local elapsed = math.max(0, now_ms - ts)
            tokens = math.min(capacity, tokens + (elapsed / 1000) * refill_per_sec)

            local allowed = 0
            local retry_after_ms = 0
            if tokens >= requested then
              tokens = tokens - requested
              allowed = 1
            else
              retry_after_ms = math.ceil(((requested - tokens) / refill_per_sec) * 1000)
            end

            redis.call('HSET', key, 'tokens', tokens, 'ts', now_ms)
            redis.call('PEXPIRE', key, math.ceil((capacity / refill_per_sec) * 1000) + 1000)

            return { allowed, math.floor(tokens), retry_after_ms }
            """;

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> SCRIPT = new DefaultRedisScript<>(LUA, List.class);

    public record RateLimitResult(boolean allowed, long remaining, long retryAfterMs) {
    }

    private final ReactiveStringRedisTemplate redis;

    public TokenBucketRateLimiter(ReactiveStringRedisTemplate redis) {
        this.redis = redis;
    }

    public Mono<RateLimitResult> tryAcquire(String key, int capacity, int refillPerSec) {
        RateLimitResult failOpen = new RateLimitResult(true, capacity, 0);
        return redis.execute(SCRIPT, List.of(key),
                        List.of(String.valueOf(capacity), String.valueOf(refillPerSec), "1"))
                .next()
                .map(TokenBucketRateLimiter::toResult)
                .onErrorResume(ex -> {
                    log.warn("Redis rate limiter unavailable, failing open: {}", ex.toString());
                    return Mono.just(failOpen);
                })
                .defaultIfEmpty(failOpen);
    }

    private static RateLimitResult toResult(List<?> r) {
        return new RateLimitResult(asLong(r.get(0)) == 1L, asLong(r.get(1)), asLong(r.get(2)));
    }

    private static long asLong(Object value) {
        return Long.parseLong(String.valueOf(value));
    }
}
