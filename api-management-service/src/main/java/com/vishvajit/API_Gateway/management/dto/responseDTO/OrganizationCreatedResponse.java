package com.vishvajit.API_Gateway.management.dto.responseDTO;

import com.vishvajit.API_Gateway.management.entity.Organization;
import com.vishvajit.API_Gateway.management.enums.OrganizationStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class OrganizationCreatedResponse {

    private Long id;
    private String name;
    private String slug;
    private OrganizationStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private String apiKey;

    public static OrganizationCreatedResponse from(Organization organization, String apiKey) {
        return new OrganizationCreatedResponse(
                organization.getId(),
                organization.getName(),
                organization.getSlug(),
                organization.getStatus(),
                organization.getCreatedAt(),
                organization.getUpdatedAt(),
                apiKey
        );
    }
}
