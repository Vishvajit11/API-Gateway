package com.vishvajit.API_Gateway.gateway.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Getter
@AllArgsConstructor
public class GatewayRoute {

    private Long id;
    private Long organizationId;
    private String organizationApiKeyHash;
    private String routeId;
    private String name;
    private String pathPattern;
    private String targetBaseUrl;
    private String targetPathPrefix;
    private Integer requestsPerMinute;
    private Integer responseTimeoutMs;
    private boolean idempotencyEnabled;
    private boolean active;
    private Long configurationVersion;
    private Set<String> allowedMethods;
    private List<HeaderRule> headerRules;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
