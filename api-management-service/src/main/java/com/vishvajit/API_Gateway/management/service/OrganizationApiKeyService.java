package com.vishvajit.API_Gateway.management.service;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

@Service
public class OrganizationApiKeyService {

    private final SecureRandom secureRandom = new SecureRandom();
    private final SecretKeySpec encryptionKey;

    public OrganizationApiKeyService(
            @Value("${organization.api-key.encryption-key:01234567890123456789012345678901}") String encryptionKey
    ) {
        if (encryptionKey.getBytes(StandardCharsets.UTF_8).length != 32) {
            throw new IllegalArgumentException("organization.api-key.encryption-key must contain 32 bytes");
        }
        this.encryptionKey = new SecretKeySpec(
                encryptionKey.getBytes(StandardCharsets.UTF_8), "AES");
    }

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

    public String encrypt(String apiKey) {
        try {
            byte[] iv = new byte[12];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(apiKey.getBytes(StandardCharsets.UTF_8));
            byte[] payload = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, payload, 0, iv.length);
            System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(payload);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not encrypt organization API key", exception);
        }
    }

    public String decrypt(String encryptedApiKey) {
        try {
            byte[] payload = Base64.getDecoder().decode(encryptedApiKey);
            byte[] iv = new byte[12];
            byte[] encrypted = new byte[payload.length - iv.length];
            System.arraycopy(payload, 0, iv, 0, iv.length);
            System.arraycopy(payload, iv.length, encrypted, 0, encrypted.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not decrypt organization API key", exception);
        }
    }
}
