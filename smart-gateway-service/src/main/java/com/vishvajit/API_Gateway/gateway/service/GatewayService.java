package com.vishvajit.API_Gateway.gateway.service;

import com.vishvajit.API_Gateway.gateway.dto.CompiledRoute;
import com.vishvajit.API_Gateway.gateway.dto.GatewayErrorResponse;
import com.vishvajit.API_Gateway.gateway.dto.GatewayRoute;
import com.vishvajit.API_Gateway.gateway.dto.HeaderRule;
import com.vishvajit.API_Gateway.gateway.exception.GatewayPolicyException;
import com.vishvajit.API_Gateway.gateway.model.RateLimitResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.net.SocketTimeoutException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

@Service
public class GatewayService {

    private final RouteRegistry routeRegistry;
    private final RateLimitingService rateLimitingService;
    private final ApiKeyAuthenticationService apiKeyAuthenticationService;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public GatewayService(
            RouteRegistry routeRegistry,
            RateLimitingService rateLimitingService,
            ApiKeyAuthenticationService apiKeyAuthenticationService,
            IdempotencyService idempotencyService
    ) {
        this.routeRegistry = routeRegistry;
        this.rateLimitingService = rateLimitingService;
        this.apiKeyAuthenticationService = apiKeyAuthenticationService;
        this.idempotencyService = idempotencyService;
    }

    public ResponseEntity<byte[]> handle(HttpServletRequest request) {

        String correlationId = getCorrelationID(request);

        Optional<CompiledRoute> matchedRoute = routeRegistry.findCompiledRoute(request.getRequestURI());

        if(!matchedRoute.isPresent()) {
            return error(HttpStatus.NOT_FOUND, "No active route matches this request",
                    correlationId, null);
        }

        CompiledRoute compiledRoute = matchedRoute.get();
        GatewayRoute route = compiledRoute.getGatewayRoute();

        String apiKey = request.getHeader("X-API-Key");
        if (!apiKeyAuthenticationService.isValid(
                apiKey,
                route.getOrganizationApiKeyHash())) {
            return error(HttpStatus.UNAUTHORIZED, "A valid X-API-Key is required",
                    correlationId, null);
        }

        Optional<Long> keyOrganizationId = routeRegistry.findOrganizationIdByApiKeyHash(
                apiKeyAuthenticationService.hash(apiKey));
        if (keyOrganizationId.isEmpty()
                || route.getOrganizationId() == null
                || !keyOrganizationId.get().equals(route.getOrganizationId())) {
            return error(HttpStatus.UNAUTHORIZED, "A valid X-API-Key is required",
                    correlationId, null);
        }

        if(!route.getAllowedMethods().contains(request.getMethod())) {
            HttpHeaders headers = new HttpHeaders();
            headers.set(HttpHeaders.ALLOW, String.join(", ", route.getAllowedMethods()));

            return error(HttpStatus.METHOD_NOT_ALLOWED, "HTTP method is not allowed for this route",
                    correlationId, headers);
        }

        RateLimitResult rateLimit = rateLimitingService.checkRateLimits(route, request.getRemoteAddr());

        HttpHeaders policyHeaders = rateLimitHeaders(rateLimit);

        if(!rateLimit.isAllowed()) {
            policyHeaders.set(HttpHeaders.RETRY_AFTER,
                    String.valueOf(rateLimit.getRetryAfterSeconds()));

            return error(HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded",
                    correlationId, policyHeaders);
        }

        try {
            byte[] requestBody = request.getInputStream().readAllBytes();
            HttpHeaders outboundHeaders = requestHeaders(request, route, correlationId);
            IdempotencyService.Claim idempotencyClaim = null;

            if (route.isIdempotencyEnabled() && "POST".equals(request.getMethod())) {
                String idempotencyKey = request.getHeader("Idempotency-Key");
                if (idempotencyKey == null || idempotencyKey.isBlank()
                        || idempotencyKey.length() > 255) {
                    return error(HttpStatus.BAD_REQUEST,
                            "A valid Idempotency-Key header is required",
                            correlationId, policyHeaders);
                }

                idempotencyClaim = idempotencyService.claim(
                        route,
                        idempotencyKey,
                        requestFingerprint(request, route, outboundHeaders, requestBody),
                        correlationId,
                        policyHeaders
                );

                if (idempotencyClaim.state() == IdempotencyService.State.REPLAY) {
                    return idempotencyClaim.response();
                }
                if (idempotencyClaim.state() == IdempotencyService.State.CONFLICT) {
                    return error(HttpStatus.CONFLICT,
                            "Idempotency-Key was already used for a different request",
                            correlationId, policyHeaders);
                }
                if (idempotencyClaim.state() == IdempotencyService.State.IN_PROGRESS) {
                    HttpHeaders headers = new HttpHeaders();
                    headers.putAll(policyHeaders);
                    headers.set(HttpHeaders.RETRY_AFTER, "1");
                    return error(HttpStatus.CONFLICT,
                            "A request with this Idempotency-Key is still in progress",
                            correlationId, headers);
                }
            }

            ResponseEntity<byte[]> response = forward(
                    request,
                    compiledRoute,
                    correlationId,
                    policyHeaders,
                    requestBody,
                    outboundHeaders
            );
            if (idempotencyClaim != null) {
                idempotencyService.complete(idempotencyClaim, response);
            }
            return response;
        } catch (IOException exception) {
            return error(HttpStatus.BAD_REQUEST, "Could not read request body",
                    correlationId, policyHeaders);
        } catch (GatewayPolicyException exception) {
            return error(exception.getStatus(), exception.getMessage(),
                    correlationId, policyHeaders);
        } catch (ResourceAccessException exception) {
            if (isTimeout(exception)) {
                return error(HttpStatus.GATEWAY_TIMEOUT, "Target service timed out",
                        correlationId, policyHeaders);
            }
            return error(HttpStatus.BAD_GATEWAY, "Could not reach target service",
                    correlationId, policyHeaders);
        } catch (RestClientException | IllegalArgumentException exception) {
            return error(HttpStatus.BAD_GATEWAY, "Could not forward request to target service",
                    correlationId, policyHeaders);
        }

    }

    private ResponseEntity<byte[]> forward(
            HttpServletRequest request,
            CompiledRoute compiledRoute,
            String correlationId,
            HttpHeaders policyHeaders,
            byte[] requestBody,
            HttpHeaders outboundHeaders
    ) throws IOException {
        GatewayRoute route = compiledRoute.getGatewayRoute();
        HttpMethod method = HttpMethod.valueOf(request.getMethod());
        URI targetUri = targetUri(request, compiledRoute);

        RestClient.RequestBodySpec outboundRequest = restClient(route.getResponseTimeoutMs())
                .method(method)
                .uri(targetUri)
                .headers(headers -> headers.putAll(outboundHeaders));

        if (requestBody.length > 0) {
            outboundRequest.body(requestBody);
        }

        return outboundRequest.exchange((clientRequest, clientResponse) -> {
            HttpHeaders responseHeaders = responseHeaders(clientResponse.getHeaders(), route);
            responseHeaders.set("X-Correlation-ID", correlationId);
            policyHeaders.forEach((name, values) -> responseHeaders.put(name, values));

            byte[] responseBody = clientResponse.getBody().readAllBytes();
            return ResponseEntity.status(clientResponse.getStatusCode())
                    .headers(responseHeaders)
                    .body(responseBody);
        });
    }

    private String requestFingerprint(
            HttpServletRequest request,
            GatewayRoute route,
            HttpHeaders headers,
            byte[] body
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String metadata = request.getMethod() + "\n"
                    + request.getRequestURI() + "\n"
                    + (request.getQueryString() == null ? "" : request.getQueryString()) + "\n"
                    + route.getConfigurationVersion() + "\n";
            digest.update(metadata.getBytes(StandardCharsets.UTF_8));

            Map<String, List<String>> sortedHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            headers.forEach((name, values) -> {
                if (!"X-Correlation-ID".equalsIgnoreCase(name)) {
                    sortedHeaders.put(name, values);
                }
            });
            sortedHeaders.forEach((name, values) -> {
                digest.update(name.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
                for (String value : values) {
                    digest.update((byte) 0);
                    digest.update(value.getBytes(StandardCharsets.UTF_8));
                }
                digest.update((byte) 0xff);
            });
            digest.update(body);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private RestClient restClient(Integer timeoutMs) {
        if (timeoutMs == null || timeoutMs < 1) {
            throw new IllegalArgumentException("Route response timeout must be greater than zero");
        }

        Duration requestTimeout = Duration.ofMillis(timeoutMs);
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(requestTimeout)
                .build();
        JdkClientHttpRequestFactory requestFactory =
                new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(requestTimeout);
        return RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    private URI targetUri(HttpServletRequest request, CompiledRoute compiledRoute) {
        String sourcePrefix = compiledRoute.getSourcePathPrefix();
        String requestPath = request.getRequestURI();
        String remainingPath = requestPath.startsWith(sourcePrefix)
                ? requestPath.substring(sourcePrefix.length())
                : requestPath;

        String targetPath = joinPaths(
                compiledRoute.getGatewayRoute().getTargetPathPrefix(),
                remainingPath
        );
        String targetBaseUrl = compiledRoute.getGatewayRoute().getTargetBaseUrl();
        StringBuilder uri = new StringBuilder(targetBaseUrl);
        if (uri.charAt(uri.length() - 1) == '/' && targetPath.startsWith("/")) {
            uri.setLength(uri.length() - 1);
        }
        uri.append(targetPath);

        String query = request.getQueryString();
        if (query != null && !query.isEmpty()) {
            uri.append('?').append(query);
        }
        return URI.create(uri.toString());
    }

    private String joinPaths(String targetPrefix, String remainingPath) {
        String prefix = targetPrefix == null ? "" : targetPrefix;
        String suffix = remainingPath == null ? "" : remainingPath;

        while (prefix.endsWith("/") && prefix.length() > 1) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        if (suffix.isEmpty()) {
            return prefix;
        }
        if (!suffix.startsWith("/")) {
            suffix = "/" + suffix;
        }
        if (prefix.endsWith("/")) {
            suffix = suffix.substring(1);
        }
        return prefix + suffix;
    }

    private HttpHeaders requestHeaders(
            HttpServletRequest request,
            GatewayRoute route,
            String correlationId
    ) {
        HttpHeaders headers = new HttpHeaders();
        Set<String> excludedHeaders = hopByHopHeaders();
        addConnectionHeaders(excludedHeaders, request.getHeader(HttpHeaders.CONNECTION));
        Enumeration<String> headerNames = request.getHeaderNames();

        if (headerNames != null) {
            while (headerNames.hasMoreElements()) {
                String name = headerNames.nextElement();
                if (excludedHeaders.contains(name.toLowerCase(Locale.ROOT))
                        || "x-api-key".equalsIgnoreCase(name)) {
                    continue;
                }
                Enumeration<String> values = request.getHeaders(name);
                while (values.hasMoreElements()) {
                    headers.add(name, values.nextElement());
                }
            }
        }

        applyHeaderRules(headers, route, "REQUEST");
        removeHopByHopHeaders(headers);
        headers.remove("X-API-Key");
        headers.set("X-Correlation-ID", correlationId);
        return headers;
    }

    private HttpHeaders responseHeaders(HttpHeaders source, GatewayRoute route) {
        HttpHeaders headers = new HttpHeaders();
        Set<String> excludedHeaders = hopByHopHeaders();
        addConnectionHeaders(excludedHeaders, source.getFirst(HttpHeaders.CONNECTION));

        source.forEach((name, values) -> {
            if (!excludedHeaders.contains(name.toLowerCase(Locale.ROOT))
                    && !"x-api-key".equalsIgnoreCase(name)) {
                headers.put(name, values);
            }
        });

        applyHeaderRules(headers, route, "RESPONSE");
        removeHopByHopHeaders(headers);
        headers.remove("X-API-Key");
        return headers;
    }

    private void applyHeaderRules(HttpHeaders headers, GatewayRoute route, String direction) {
        List<HeaderRule> rules = route.getHeaderRules();
        if (rules == null) {
            return;
        }

        for (HeaderRule rule : rules) {
            if (!direction.equalsIgnoreCase(rule.getDirection())) {
                continue;
            }
            if ("REMOVE".equalsIgnoreCase(rule.getAction())) {
                headers.remove(rule.getHeaderName());
            } else if ("ADD".equalsIgnoreCase(rule.getAction())) {
                headers.add(rule.getHeaderName(), rule.getHeaderValue());
            }
        }
    }

    private Set<String> hopByHopHeaders() {
        Set<String> headers = new HashSet<>(List.of(
                "connection",
                "keep-alive",
                "proxy-authenticate",
                "proxy-authorization",
                "te",
                "trailer",
                "transfer-encoding",
                "upgrade",
                "host",
                "content-length"
        ));
        return headers;
    }

    private void removeHopByHopHeaders(HttpHeaders headers) {
        Set<String> excludedHeaders = hopByHopHeaders();
        addConnectionHeaders(excludedHeaders, headers.getFirst(HttpHeaders.CONNECTION));
        for (String name : excludedHeaders) {
            headers.remove(name);
        }
    }

    private void addConnectionHeaders(Set<String> excludedHeaders, String connectionHeader) {
        if (connectionHeader == null || connectionHeader.isBlank()) {
            return;
        }
        for (String name : connectionHeader.split(",")) {
            excludedHeaders.add(name.trim().toLowerCase(Locale.ROOT));
        }
    }

    private boolean isTimeout(Throwable exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private String getCorrelationID(HttpServletRequest request) {
        String correlationId = request.getHeader("X-Correlation-ID");

        if(correlationId == null || correlationId.trim().isEmpty()) {
            return UUID.randomUUID().toString();
        }

        return correlationId;
    }

    private HttpHeaders rateLimitHeaders(RateLimitResult result) {
        HttpHeaders headers = new HttpHeaders();
        if(result.getLimit() > 0) {
            headers.set("X-RateLimit-Limit", String.valueOf(result.getLimit()));
            headers.set("X-RateLimit-Remaining", String.valueOf(result.getRemaining()));
        }
        return headers;
    }

    private ResponseEntity<byte[]> error(
            HttpStatusCode statusCode,
            String message,
            String correlationId,
            HttpHeaders additionalHeaders
    ) {

        GatewayErrorResponse errorResponse
                = new GatewayErrorResponse(
                        statusCode.value(),
                        message,
                        correlationId,
                        LocalDateTime.now()
                );

        HttpHeaders headers = additionalHeaders == null ? new HttpHeaders() : additionalHeaders;

        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Correlation-ID", correlationId);

        return ResponseEntity.status(statusCode)
                .headers(headers)
                .body(objectMapper.writeValueAsString(errorResponse)
                        .getBytes(StandardCharsets.UTF_8)
                );
    }

}
