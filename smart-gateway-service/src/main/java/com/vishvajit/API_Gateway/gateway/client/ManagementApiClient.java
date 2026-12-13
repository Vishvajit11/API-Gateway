package com.vishvajit.API_Gateway.gateway.client;

import com.vishvajit.API_Gateway.gateway.dto.GatewayRoute;
import com.vishvajit.API_Gateway.gateway.dto.LoginRequest;
import com.vishvajit.API_Gateway.gateway.dto.LoginResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;

@Component
public class ManagementApiClient {

    private final RestClient restClient;
    private final String username;
    private final String password;
    private String jwtToken;
    private Instant tokenExpiresAt;

    public ManagementApiClient(
            @Value("${management.api.base-url}") String baseUrl,
            @Value("${management.api.username}") String username,
            @Value("${management.api.password}") String password
    ) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        this.username = username;
        this.password = password;
    }

    public List<GatewayRoute> fetchActiveRoutes() {
        ensureToken();

        try {
            return requestRoute();
        } catch(HttpClientErrorException e) {
            if(e.getStatusCode() != HttpStatus.UNAUTHORIZED) {
                throw e;
            }
            authenticate();
            return requestRoute();
        }
    }

    private synchronized void ensureToken() {
        if(jwtToken == null || tokenExpiresAt == null ||
                Instant.now().plusSeconds(30).isAfter(tokenExpiresAt)) {
            authenticate();
        }
    }

    private synchronized void authenticate() {

        LoginResponse response = restClient.post()
                .uri("/api/auth/login")
                .body(new LoginRequest(username, password))
                .retrieve()
                .body(LoginResponse.class);

        if(response == null || response.getToken() == null ||
            !"GATEWAY_SERVICE".equals(response.getRole())) {
                throw new IllegalStateException("API Management did not return a GATEWAY_SERVICE token");
        }

        jwtToken = response.getToken();
        tokenExpiresAt = Instant.now().plusSeconds(response.getExpiresInSeconds());
    }

    private List<GatewayRoute> requestRoute() {
        return restClient
                .get()
                .uri("/api/gateway/routes")
                .header("Authorization", "Bearer "+jwtToken)
                .retrieve()
                .body(new ParameterizedTypeReference<List<GatewayRoute>>() { });
    }
}
