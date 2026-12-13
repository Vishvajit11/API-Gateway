package com.vishvajit.API_Gateway.gateway.service;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
public class ApiKeyAuthenticationService {

    public boolean isValid(String apiKey, String expectedHash) {
        if (apiKey == null || apiKey.isBlank() || expectedHash == null || expectedHash.isBlank()) {
            return false;
        }

        byte[] providedHash = hash(apiKey).getBytes(StandardCharsets.US_ASCII);
        byte[] storedHash = expectedHash.getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(providedHash, storedHash);
    }

    private String hash(String apiKey) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(apiKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
