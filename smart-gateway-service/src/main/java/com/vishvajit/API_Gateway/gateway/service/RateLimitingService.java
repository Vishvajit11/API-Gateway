package com.vishvajit.API_Gateway.gateway.service;

import com.vishvajit.API_Gateway.gateway.dto.GatewayRoute;
import com.vishvajit.API_Gateway.gateway.exception.GatewayPolicyException;
import com.vishvajit.API_Gateway.gateway.model.RateLimitResult;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class RateLimitingService {

    private static final long WINDOW_MILLIS = 60_000;

    private static final String SLIDING_WINDOW_SCRIPT = """
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local redis_time = redis.call('TIME')
            local now = tonumber(redis_time[1]) * 1000 +
                math.floor(tonumber(redis_time[2]) / 1000)
            local cutoff = now - window

            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', cutoff)
            local current = redis.call('ZCARD', KEYS[1])

            if current >= limit then
                local index = current - limit
                local expiring = redis.call('ZRANGE', KEYS[1], index, index, 'WITHSCORES')
                local retry_ms = tonumber(expiring[2]) + window - now
                return 'DENY:' .. tostring(current) .. ':' ..
                    tostring(math.max(1, math.ceil(retry_ms / 1000)))
            end

            redis.call('ZADD', KEYS[1], now, ARGV[1])
            redis.call('PEXPIRE', KEYS[1], window)
            current = current + 1
            return 'ALLOW:' .. tostring(current) .. ':0'
            """;

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<String> rateLimitScript;

    public RateLimitingService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;

        this.rateLimitScript = new DefaultRedisScript<String>();
        this.rateLimitScript.setResultType(String.class);
        this.rateLimitScript.setScriptText(SLIDING_WINDOW_SCRIPT);
    }

    public RateLimitResult checkRateLimits(GatewayRoute route, String clientIp) {
        if(route.getRequestsPerMinute() == null) {
            return RateLimitResult.skipped();
        }

        long limit = route.getRequestsPerMinute();
        if (limit < 1) {
            throw unavailable();
        }

        String key = "gateway:rate:" + route.getOrganizationId() + ":" + route.getRouteId() + ":" +
                (clientIp == null ? "unknown" : clientIp.replace(':', '_'));

        try {
            String result = redisTemplate.execute(
                    rateLimitScript,
                    List.of(key),
                    UUID.randomUUID().toString(),
                    String.valueOf(WINDOW_MILLIS),
                    String.valueOf(limit)
            );

            if (result == null) {
                throw unavailable();
            }

            String[] values = result.split(":", -1);
            if (values.length != 3 || (!"ALLOW".equals(values[0]) && !"DENY".equals(values[0]))) {
                throw unavailable();
            }

            long current = Long.parseLong(values[1]);
            long retryAfterSeconds = Long.parseLong(values[2]);
            boolean allowed = "ALLOW".equals(values[0]);
            return new RateLimitResult(allowed, limit,
                    Math.max(limit - current, 0), retryAfterSeconds);
        }
        catch(GatewayPolicyException exception) {
            throw exception;
        }
        catch(Exception exception) {
            throw unavailable();
        }
    }

    private GatewayPolicyException unavailable() {
        return new GatewayPolicyException(HttpStatus.SERVICE_UNAVAILABLE,
                "Rate limiting is temporarily unavailable", "POLICY_UNAVAILABLE");
    }

}
