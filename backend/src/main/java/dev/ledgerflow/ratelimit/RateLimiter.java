package dev.ledgerflow.ratelimit;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Fixed-window counter in Redis, shared by all app instances. INCR and the first PEXPIRE run in
 * one Lua script, so a crash can never leave a counter without an expiry.
 *
 * <p>Fails open: if Redis is unavailable, requests are allowed and a metric is incremented. Rate
 * limiting protects capacity; it is not what keeps money correct (the database does that), so
 * an outage of Redis must not take payments down with it.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private static final RedisScript<List> SCRIPT = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return {count, redis.call('PTTL', KEYS[1])}
            """, List.class);

    private final StringRedisTemplate redis;
    private final MeterRegistry meters;

    public RateLimiter(StringRedisTemplate redis, MeterRegistry meters) {
        this.redis = redis;
        this.meters = meters;
    }

    public Decision tryAcquire(String key, int limit, Duration window) {
        try {
            List<?> result = redis.execute(SCRIPT, List.of("rl:" + key), Long.toString(window.toMillis()));
            long count = ((Number) result.get(0)).longValue();
            long ttlMillis = Math.max(0, ((Number) result.get(1)).longValue());
            boolean allowed = count <= limit;
            if (!allowed) {
                meters.counter("ledgerflow.ratelimit.rejected", "bucket", key.substring(0, key.indexOf(':'))).increment();
            }
            return new Decision(allowed, limit, Math.max(0, limit - count), Duration.ofMillis(ttlMillis));
        } catch (RuntimeException e) {
            meters.counter("ledgerflow.ratelimit.unavailable").increment();
            log.warn("Rate limiter unavailable, allowing request: {}", e.getMessage());
            return new Decision(true, limit, limit, window);
        }
    }

    public record Decision(boolean allowed, int limit, long remaining, Duration resetIn) {
    }
}
