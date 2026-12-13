package com.vishvajit.API_Gateway.gateway.service;

import com.vishvajit.API_Gateway.gateway.dto.GatewayRoute;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IdempotencyServiceTests {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final HashOperations<String, Object, Object> hashOperations = mock(HashOperations.class);
    private final IdempotencyService service =
            new IdempotencyService(redisTemplate, new ObjectMapper());

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
    }

    @Test
    void claimsNewRequestAtomically() {
        when(redisTemplate.execute(
                any(DefaultRedisScript.class), anyList(), any(), any(), any()
        )).thenReturn("CLAIMED");

        IdempotencyService.Claim claim = service.claim(
                route(), "key-1", "fingerprint", "correlation-1", new HttpHeaders());

        assertEquals(IdempotencyService.State.CLAIMED, claim.state());
        assertNotNull(claim.redisKey());
        assertNotNull(claim.owner());
    }

    @Test
    void rejectsReuseWithDifferentRequestFingerprint() {
        when(redisTemplate.execute(
                any(DefaultRedisScript.class), anyList(), any(), any(), any()
        )).thenReturn("CONFLICT");

        IdempotencyService.Claim claim = service.claim(
                route(), "key-1", "different-fingerprint", "correlation-1", new HttpHeaders());

        assertEquals(IdempotencyService.State.CONFLICT, claim.state());
    }

    @Test
    void reportsConcurrentRequestAsInProgress() {
        when(redisTemplate.execute(
                any(DefaultRedisScript.class), anyList(), any(), any(), any()
        )).thenReturn("IN_PROGRESS");

        IdempotencyService.Claim claim = service.claim(
                route(), "key-1", "fingerprint", "correlation-1", new HttpHeaders());

        assertEquals(IdempotencyService.State.IN_PROGRESS, claim.state());
    }

    @Test
    void replaysCachedResponseWithCurrentRequestHeaders() {
        when(redisTemplate.execute(
                any(DefaultRedisScript.class), anyList(), any(), any(), any()
        )).thenReturn("REPLAY");
        when(hashOperations.get(anyString(), eq("response"))).thenReturn(
                "{\"statusCode\":201,\"headers\":{\"Content-Type\":[\"application/json\"]," +
                        "\"X-Correlation-ID\":[\"old-correlation\"]},\"body\":\"e30=\"}");

        HttpHeaders policyHeaders = new HttpHeaders();
        policyHeaders.set("X-RateLimit-Remaining", "2");

        IdempotencyService.Claim claim = service.claim(
                route(), "key-1", "fingerprint", "new-correlation", policyHeaders);

        assertEquals(IdempotencyService.State.REPLAY, claim.state());
        assertEquals(HttpStatus.CREATED, claim.response().getStatusCode());
        assertEquals("{}", new String(claim.response().getBody()));
        assertEquals("new-correlation", claim.response().getHeaders().getFirst("X-Correlation-ID"));
        assertEquals("2", claim.response().getHeaders().getFirst("X-RateLimit-Remaining"));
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
                100,
                1000,
                true,
                true,
                1L,
                Set.of("POST"),
                List.of(),
                null,
                null
        );
    }
}
