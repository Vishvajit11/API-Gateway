package com.vishvajit.API_Gateway.gateway.service;

import com.vishvajit.API_Gateway.gateway.dto.GatewayRoute;
import com.vishvajit.API_Gateway.gateway.exception.GatewayPolicyException;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
public class IdempotencyService {

    private static final long IN_PROGRESS_TTL_MILLIS = 5 * 60 * 1000;
    private static final long COMPLETED_TTL_MILLIS = 24 * 60 * 60 * 1000;

    private static final String CLAIM_SCRIPT =
            "local state = redis.call('HGET', KEYS[1], 'state'); " +
            "if not state then " +
            "redis.call('HSET', KEYS[1], 'state', 'IN_PROGRESS', " +
            "'fingerprint', ARGV[1], 'owner', ARGV[2]); " +
            "redis.call('PEXPIRE', KEYS[1], ARGV[3]); " +
            "return 'CLAIMED'; " +
            "end; " +
            "if redis.call('HGET', KEYS[1], 'fingerprint') ~= ARGV[1] then " +
            "return 'CONFLICT'; " +
            "end; " +
            "if state == 'COMPLETED' then return 'REPLAY'; end; " +
            "return 'IN_PROGRESS';";

    private static final String COMPLETE_SCRIPT =
            "if redis.call('HGET', KEYS[1], 'state') ~= 'IN_PROGRESS' or " +
            "redis.call('HGET', KEYS[1], 'owner') ~= ARGV[1] then return 0; end; " +
            "redis.call('HSET', KEYS[1], 'state', 'COMPLETED', 'response', ARGV[2]); " +
            "redis.call('HDEL', KEYS[1], 'owner'); " +
            "redis.call('PEXPIRE', KEYS[1], ARGV[3]); " +
            "return 1;";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final DefaultRedisScript<String> claimScript;
    private final DefaultRedisScript<Long> completeScript;

    public IdempotencyService(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper
    ) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;

        this.claimScript = new DefaultRedisScript<>();
        this.claimScript.setResultType(String.class);
        this.claimScript.setScriptText(CLAIM_SCRIPT);

        this.completeScript = new DefaultRedisScript<>();
        this.completeScript.setResultType(Long.class);
        this.completeScript.setScriptText(COMPLETE_SCRIPT);
    }

    public Claim claim(
            GatewayRoute route,
            String idempotencyKey,
            String requestFingerprint,
            String correlationId,
            HttpHeaders policyHeaders
    ) {
        String redisKey = redisKey(route, idempotencyKey);
        String owner = UUID.randomUUID().toString();
        long responseTimeoutMs = route.getResponseTimeoutMs() == null
                ? 0L : route.getResponseTimeoutMs().longValue();
        long inProgressTtlMillis = Math.max(
                IN_PROGRESS_TTL_MILLIS,
                responseTimeoutMs + 30_000L
        );

        try {
            String result = redisTemplate.execute(
                    claimScript,
                    List.of(redisKey),
                    requestFingerprint,
                    owner,
                    String.valueOf(inProgressTtlMillis)
            );

            if ("CLAIMED".equals(result)) {
                return new Claim(State.CLAIMED, redisKey, owner, null);
            }
            if ("CONFLICT".equals(result)) {
                return new Claim(State.CONFLICT, null, null, null);
            }
            if ("IN_PROGRESS".equals(result)) {
                return new Claim(State.IN_PROGRESS, null, null, null);
            }
            if ("REPLAY".equals(result)) {
                Object storedResponse = redisTemplate.opsForHash().get(redisKey, "response");
                if (!(storedResponse instanceof String responseJson)) {
                    throw unavailable();
                }
                return new Claim(
                        State.REPLAY,
                        null,
                        null,
                        restoreResponse(responseJson, correlationId, policyHeaders)
                );
            }
            throw unavailable();
        } catch (DataAccessException | JacksonException | IllegalArgumentException exception) {
            throw unavailable(exception);
        }
    }

    public void complete(Claim claim, ResponseEntity<byte[]> response) {
        try {
            String serializedResponse = serializeResponse(response);
            Long completed = redisTemplate.execute(
                    completeScript,
                    List.of(claim.redisKey()),
                    claim.owner(),
                    serializedResponse,
                    String.valueOf(COMPLETED_TTL_MILLIS)
            );
            if (!Long.valueOf(1).equals(completed)) {
                throw unavailable();
            }
        } catch (DataAccessException | JacksonException exception) {
            throw unavailable(exception);
        }
    }

    private String redisKey(GatewayRoute route, String idempotencyKey) {
        return "gateway:idempotency:" + route.getOrganizationId() + ":" +
                route.getRouteId() + ":" + hash(idempotencyKey);
    }

    private String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private String serializeResponse(ResponseEntity<byte[]> response) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        response.getHeaders().forEach((name, values) -> headers.put(name, List.copyOf(values)));

        CachedResponse cachedResponse = new CachedResponse(
                response.getStatusCode().value(),
                headers,
                Base64.getEncoder().encodeToString(
                        response.getBody() == null ? new byte[0] : response.getBody())
        );
        return objectMapper.writeValueAsString(cachedResponse);
    }

    private ResponseEntity<byte[]> restoreResponse(
            String responseJson,
            String correlationId,
            HttpHeaders policyHeaders
    ) {
        CachedResponse cachedResponse = objectMapper.readValue(responseJson, CachedResponse.class);
        HttpHeaders headers = new HttpHeaders();
        cachedResponse.headers().forEach(headers::put);
        headers.set("X-Correlation-ID", correlationId);
        policyHeaders.forEach(headers::put);

        byte[] body = Base64.getDecoder().decode(cachedResponse.body());
        return ResponseEntity.status(HttpStatusCode.valueOf(cachedResponse.statusCode()))
                .headers(headers)
                .body(body);
    }

    private GatewayPolicyException unavailable() {
        return unavailable(null);
    }

    private GatewayPolicyException unavailable(Exception cause) {
        GatewayPolicyException exception = new GatewayPolicyException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Idempotency storage is temporarily unavailable",
                "POLICY_UNAVAILABLE"
        );
        if (cause != null) {
            exception.initCause(cause);
        }
        return exception;
    }

    public enum State {
        CLAIMED,
        REPLAY,
        IN_PROGRESS,
        CONFLICT
    }

    public record Claim(
            State state,
            String redisKey,
            String owner,
            ResponseEntity<byte[]> response
    ) {}

    private record CachedResponse(
            int statusCode,
            Map<String, List<String>> headers,
            String body
    ) {}
}
