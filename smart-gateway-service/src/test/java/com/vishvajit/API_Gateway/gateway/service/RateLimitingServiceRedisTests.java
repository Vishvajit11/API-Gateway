package com.vishvajit.API_Gateway.gateway.service;

import com.vishvajit.API_Gateway.gateway.dto.GatewayRoute;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "REDIS_HOST", matches = ".+")
class RateLimitingServiceRedisTests {

    @Test
    void slidingWindowAllowsThenDeniesRequestsAtLimit() {
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(
                System.getenv("REDIS_HOST"),
                Integer.parseInt(System.getenv().getOrDefault("REDIS_PORT", "6379"))
        );
        LettuceConnectionFactory connectionFactory =
                new LettuceConnectionFactory(configuration);
        connectionFactory.afterPropertiesSet();

        StringRedisTemplate redisTemplate = new StringRedisTemplate(connectionFactory);
        RateLimitingService service = new RateLimitingService(redisTemplate);
        GatewayRoute route = route();
        redisTemplate.delete("gateway:rate:" + route.getOrganizationId() + ":" + route.getRouteId() + ":127.0.0.1");

        assertTrue(service.checkRateLimits(route, "127.0.0.1").isAllowed());
        assertFalse(service.checkRateLimits(route, "127.0.0.1").isAllowed());

        redisTemplate.delete("gateway:rate:" + route.getOrganizationId() + ":" + route.getRouteId() + ":127.0.0.1");
        connectionFactory.destroy();
    }

    private GatewayRoute route() {
        return new GatewayRoute(
                1L,
                7L,
                null,
                "orders",
                "Orders",
                "/acme/orders/**",
                "http://localhost:9000",
                "/orders",
                1,
                1000,
                false,
                true,
                1L,
                Set.of("GET"),
                List.of(),
                null,
                null
        );
    }
}
