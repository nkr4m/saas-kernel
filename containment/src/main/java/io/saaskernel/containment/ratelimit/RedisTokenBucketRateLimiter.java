package io.saaskernel.containment.ratelimit;

import io.saaskernel.observability.log.LogMarkers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.Collections;
import java.util.List;

public class RedisTokenBucketRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisTokenBucketRateLimiter.class);

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> script;
    private final String keyPrefix;
    private final boolean failOpen;

    public RedisTokenBucketRateLimiter(StringRedisTemplate redisTemplate,
                                       String keyPrefix,
                                       boolean failOpen) {
        this.redisTemplate = redisTemplate;
        this.keyPrefix = (keyPrefix == null || keyPrefix.isBlank()) ? "rl:" : keyPrefix;
        this.failOpen = failOpen;

        DefaultRedisScript<List> s = new DefaultRedisScript<>();
        s.setLocation(new ClassPathResource("lua/token_bucket.lua"));
        s.setResultType(List.class);
        this.script = s;
    }

    public RateLimitDecision tryConsume(String tenantId,
                                        int capacity,
                                        double refillPerSecond,
                                        int cost) {
        if (cost <= 0) {
            return new RateLimitDecision(true, capacity, 0, false);
        }
        String key = keyPrefix + tenantId;
        try {
            List<?> result = redisTemplate.execute(
                    script,
                    Collections.singletonList(key),
                    String.valueOf(capacity),
                    String.valueOf(refillPerSecond),
                    String.valueOf(cost)
            );
            if (result == null || result.size() < 3) {
                throw new IllegalStateException("Unexpected Redis Lua response: " + result);
            }
            boolean allowed = ((Number) result.get(0)).longValue() == 1L;
            long remaining = ((Number) result.get(1)).longValue();
            long retryAfterMs = ((Number) result.get(2)).longValue();
            return new RateLimitDecision(allowed, remaining, retryAfterMs, false);
        } catch (Exception ex) {
            log.warn(LogMarkers.APP,
                    "Redis rate limiter unavailable for tenant_id={}, fail_open={}",
                    tenantId, failOpen, ex);
            return new RateLimitDecision(failOpen, -1, failOpen ? 0 : 1000L, true);
        }
    }
}