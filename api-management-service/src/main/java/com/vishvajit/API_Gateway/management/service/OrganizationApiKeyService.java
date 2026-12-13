package com.vishvajit.API_Gateway.management.service;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class OrganizationApiKeyService {

    private final SecureRandom secureRandom = new SecureRandom();

    public String generate() {
        byte[] keyBytes = new byte[32];
        secureRandom.nextBytes(keyBytes);
        return "gw_" + Base64.getUrlEncoder().withoutPadding().encodeToString(keyBytes);
    }

    public String hash(String apiKey) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(apiKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
