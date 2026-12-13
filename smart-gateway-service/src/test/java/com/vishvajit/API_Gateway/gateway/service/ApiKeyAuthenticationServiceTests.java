package com.vishvajit.API_Gateway.gateway.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiKeyAuthenticationServiceTests {

    private final ApiKeyAuthenticationService service = new ApiKeyAuthenticationService();

    @Test
    void acceptsMatchingApiKeyAndStoredHash() throws Exception {
        String apiKey = "organization-secret";
        String hash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(apiKey.getBytes(StandardCharsets.UTF_8)));

        assertTrue(service.isValid(apiKey, hash));
    }

    @Test
    void rejectsMissingOrIncorrectApiKey() throws Exception {
        String hash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest("organization-secret".getBytes(StandardCharsets.UTF_8)));

        assertFalse(service.isValid(null, hash));
        assertFalse(service.isValid("wrong-key", hash));
        assertFalse(service.isValid("organization-secret", null));
    }
}
