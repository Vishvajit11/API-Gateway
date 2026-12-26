package com.vishvajit.API_Gateway.management.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrganizationApiKeyServiceTests {

    private final OrganizationApiKeyService service = new OrganizationApiKeyService();

    @Test
    void generatesUniqueKeysAndHashesThem() {
        String firstKey = service.generate();
        String secondKey = service.generate();

        assertTrue(firstKey.startsWith("gw_"));
        assertNotEquals(firstKey, secondKey);

        String hash = service.hash(firstKey);
        assertNotNull(hash);
        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertNotEquals(firstKey, hash);
    }
}
