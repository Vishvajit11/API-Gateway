package com.vishvajit.API_Gateway.management.controller;

import com.vishvajit.API_Gateway.management.dto.requstDTO.OrganizationRequest;
import com.vishvajit.API_Gateway.management.dto.requstDTO.OrganizationStatusRequest;
import com.vishvajit.API_Gateway.management.dto.requstDTO.TenantAdminRequest;
import com.vishvajit.API_Gateway.management.dto.responseDTO.ApiKeyResponse;
import com.vishvajit.API_Gateway.management.dto.responseDTO.OrganizationCreatedResponse;
import com.vishvajit.API_Gateway.management.dto.responseDTO.OrganizationResponse;
import com.vishvajit.API_Gateway.management.dto.responseDTO.TenantAdminResponse;
import com.vishvajit.API_Gateway.management.service.OrganizationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/platform/organizations")
public class PlatformOrganizationController {

    private final OrganizationService organizationService;

    public PlatformOrganizationController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    // CRUD --> organization

    @PostMapping
    public ResponseEntity<OrganizationCreatedResponse> create(
            @Valid @RequestBody OrganizationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(organizationService.create(request));
    }

    @GetMapping
    public ResponseEntity<List<OrganizationResponse>> findAll() {
        return ResponseEntity.ok(organizationService.findAll());
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrganizationResponse> findById(@PathVariable Long id) {
        return ResponseEntity.ok(organizationService.findById(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<OrganizationResponse> update(@PathVariable Long id,
                                                       @Valid @RequestBody OrganizationRequest request) {
        return ResponseEntity.ok(organizationService.update(id, request));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<OrganizationResponse> changeStatus(
            @PathVariable Long id,
            @Valid @RequestBody OrganizationStatusRequest request
    ) {
        return ResponseEntity.ok(organizationService.changeStatus(id, request));
    }

    @PostMapping("/{id}/api-key/rotate")
    public ResponseEntity<ApiKeyResponse> rotateApiKey(@PathVariable Long id) {
        return ResponseEntity.ok(organizationService.rotateApiKey(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        organizationService.delete(id);
        return ResponseEntity.noContent().build();
    }

    // CRUD --> Tenant Admins
    @PostMapping("/{organizationId}/tenant-admin")
    public ResponseEntity<TenantAdminResponse> createTenantAdmin(@PathVariable Long organizationId,
                                                                 @Valid @RequestBody TenantAdminRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(organizationService.createTenantAdmin(organizationId, request));
    }

    @GetMapping("/{organizationId}/tenant-admin")
    public ResponseEntity<TenantAdminResponse> getTenantAdmin(@PathVariable Long organizationId) {
        return ResponseEntity.ok(organizationService.getTenantAdmin(organizationId));
    }

    @PutMapping("/{organizationId}/tenant-admin")
    public ResponseEntity<TenantAdminResponse> updateTenantAdmin(
            @PathVariable Long organizationId,
            @Valid @RequestBody TenantAdminRequest request
    ) {
        return ResponseEntity.ok(organizationService.updateTenantAdmin(organizationId, request));
    }

    @DeleteMapping("/{organizationId}/tenant-admin")
    public ResponseEntity<Void> deleteTenantAdmin(@PathVariable Long organizationId) {
        organizationService.deleteTenantAdmin(organizationId);
        return ResponseEntity.noContent().build();
    }

}
