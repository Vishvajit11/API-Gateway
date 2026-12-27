package com.vishvajit.API_Gateway.management.service;

import com.vishvajit.API_Gateway.management.dto.requstDTO.OrganizationRequest;
import com.vishvajit.API_Gateway.management.dto.requstDTO.OrganizationStatusRequest;
import com.vishvajit.API_Gateway.management.dto.requstDTO.TenantAdminRequest;
import com.vishvajit.API_Gateway.management.dto.requstDTO.TenantOrganizationRequest;
import com.vishvajit.API_Gateway.management.dto.responseDTO.ApiKeyResponse;
import com.vishvajit.API_Gateway.management.dto.responseDTO.OrganizationResponse;
import com.vishvajit.API_Gateway.management.dto.responseDTO.TenantAdminResponse;
import com.vishvajit.API_Gateway.management.entity.ManagementUser;
import com.vishvajit.API_Gateway.management.entity.Organization;
import com.vishvajit.API_Gateway.management.entity.Role;
import com.vishvajit.API_Gateway.management.enums.OrganizationStatus;
import com.vishvajit.API_Gateway.management.event.GatewayConfigurationEventService;
import com.vishvajit.API_Gateway.management.exception.ApiException;
import com.vishvajit.API_Gateway.management.repository.ManagementUserRepository;
import com.vishvajit.API_Gateway.management.repository.OrganizationRepository;
import com.vishvajit.API_Gateway.management.repository.RoleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class OrganizationService {

    private final OrganizationRepository organizationRepository;
    private final ManagementUserRepository managementUserRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final OrganizationApiKeyService organizationApiKeyService;
    private final TenantContext tenantContext;
    private final AuditService auditService;
    private final GatewayConfigurationEventService eventService;

    public OrganizationService(
            OrganizationRepository organizationRepository,
            ManagementUserRepository managementUserRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            OrganizationApiKeyService organizationApiKeyService,
            TenantContext tenantContext,
            AuditService auditService,
            GatewayConfigurationEventService eventService
    ) {
        this.organizationRepository = organizationRepository;
        this.managementUserRepository = managementUserRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.organizationApiKeyService = organizationApiKeyService;
        this.tenantContext = tenantContext;
        this.auditService = auditService;
        this.eventService = eventService;
    }

    @Transactional
    public OrganizationResponse create(OrganizationRequest request) {

        long startedAt = System.currentTimeMillis();
        checkUnique(request.getName(), request.getSlug(), null);

        Organization organization = new Organization();
        organization.setName(request.getName());
        organization.setSlug(request.getSlug());
        organization.setStatus(OrganizationStatus.PENDING);
        organization.setCreatedAt(LocalDateTime.now());
        organization.setUpdatedAt(LocalDateTime.now());

        organizationRepository.save(organization);

        auditService.record(
                organization, "CREATE_ORGANIZATION", "ORGANIZATION",
                organization.getId().toString(), startedAt,
                "Organization created in PENDING status"
        );

        return OrganizationResponse.from(organization);
    }

    @Transactional(readOnly = true)
    public List<OrganizationResponse> findAll() {
        List<OrganizationResponse> response = new ArrayList<>();

        for(Organization organization :
                organizationRepository.findAllByStatusNot(OrganizationStatus.DELETED)) {
            response.add(OrganizationResponse.from(organization));
        }
        return response;
    }

    @Transactional(readOnly = true)
    public OrganizationResponse findById(Long id) {
        return OrganizationResponse.from(getOrganization(id));
    }

    @Transactional
    public ApiKeyResponse rotateApiKey(Long organizationId) {
        long startedAt = System.currentTimeMillis();
        Organization organization = getOrganization(organizationId);
        String apiKey = organizationApiKeyService.generate();
        organization.setApiKeyHash(organizationApiKeyService.hash(apiKey));
        organization.setApiKeyEncrypted(organizationApiKeyService.encrypt(apiKey));
        organization.setUpdatedAt(LocalDateTime.now());

        auditService.record(
                organization,
                "ROTATE_ORGANIZATION_API_KEY",
                "ORGANIZATION",
                organizationId.toString(),
                startedAt,
                "Organization API key rotated"
        );

        eventService.publishEvent(
                "ORGANIZATION_API_KEY_ROTATED",
                organization.getId(),
                null,
                null
        );

        return new ApiKeyResponse(organizationId, apiKey);
    }

    @Transactional
    public OrganizationResponse update(Long id, OrganizationRequest request) {

        long startedAt = System.currentTimeMillis();
        Organization organization = getOrganization(id);

        checkUnique(request.getName(), request.getSlug(), id);

        organization.setName(request.getName());
        organization.setSlug(request.getSlug());
        organization.setUpdatedAt(LocalDateTime.now());

        auditService.record(organization, "UPDATE_ORGANIZATION",
                "ORGANIZATION", id.toString(), startedAt,
                 "Organization name and slug updated");

        eventService.publishEvent(
                "ORGANIZATION_UPDATED",
                organization.getId(),
                null,
                null
        );

        return OrganizationResponse.from(organization);
    }

    @Transactional
    public OrganizationResponse changeStatus(Long id, OrganizationStatusRequest request) {

        long startedAt = System.currentTimeMillis();
        Organization organization = getOrganization(id);

        if(request.getStatus() == OrganizationStatus.DELETED) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Use DELETE to soft-delete an organization");
        }

        organization.setStatus(request.getStatus());
        organization.setUpdatedAt(LocalDateTime.now());

        auditService.record(organization,
                "CHANGE_ORGANIZATION_STATUS",
                "ORGANIZATION",
                id.toString(),
                startedAt,
                "Status changed to "+request.getStatus()
        );

        eventService.publishEvent(
                "ORGANIZATION_"+request.getStatus(),
                organization.getId(),
                null,
                null
        );

        return OrganizationResponse.from(organization);
    }

    @Transactional
    public void delete(Long id) {

        long startedAt = System.currentTimeMillis();

        Organization organization = getOrganization(id);
        organization.setStatus(OrganizationStatus.DELETED);
        organization.setDeletedAt(LocalDateTime.now());
        organization.setUpdatedAt(LocalDateTime.now());

        auditService.record(
                organization,
                "DELETE_ORGANIZATION",
                "ORGANIZATION",
                id.toString(),
                startedAt,
                "Organization soft-deleted"
        );

        eventService.publishEvent(
                "ORGANIZATION_DELETED",
                organization.getId(),
                null,
                null
        );
    }

    @Transactional
    public TenantAdminResponse createTenantAdmin(Long organizationId, TenantAdminRequest request) {

        long startedAt = System.currentTimeMillis();
        Organization organization = getOrganization(organizationId);

        if(managementUserRepository.findByOrganizationId(organizationId).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This organization already has a tenant administrator");
        }

        if(managementUserRepository.existsByUsername(request.getUsername())) {
            throw new ApiException(HttpStatus.CONFLICT, "Username already exists");
        }

        Role role = roleRepository.findByName("TENANT_ADMIN")
                .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "TENANT_ADMIN role is missing"));

        ManagementUser user = new ManagementUser();
        user.setOrganization(organization);
        user.setRole(role);
        user.setUsername(request.getUsername());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setEnabled(request.isEnabled());
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        managementUserRepository.save(user);

        if (organization.getApiKeyHash() == null || organization.getApiKeyEncrypted() == null) {
            String apiKey = organizationApiKeyService.generate();
            organization.setApiKeyHash(organizationApiKeyService.hash(apiKey));
            organization.setApiKeyEncrypted(organizationApiKeyService.encrypt(apiKey));
        }

        auditService.record(organization,
                "CREATE_TENANT_ADMIN",
                "MANAGEMENT_USER",
                user.getId().toString(),
                startedAt,
                "Tenant administrator created"
        );

        return TenantAdminResponse.from(user);
    }

    @Transactional(readOnly = true)
    public TenantAdminResponse getTenantAdmin(Long organizationId) {
        return TenantAdminResponse.from(getTenantAdminEntity(organizationId));
    }

    @Transactional
    public TenantAdminResponse updateTenantAdmin(
            Long organizationId, TenantAdminRequest request
    ) {
        long startedAt = System.currentTimeMillis();
        ManagementUser user = getTenantAdminEntity(organizationId);

        if(!user.getUsername().equals(request.getUsername())
                && managementUserRepository.existsByUsername(request.getUsername())) {
            throw new ApiException(HttpStatus.CONFLICT, "Username already exists");
        }

        user.setUsername(request.getUsername());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setEnabled(request.isEnabled());
        user.setUpdatedAt(LocalDateTime.now());

        auditService.record(user.getOrganization(),
                "UPDATE_TENANT_ADMIN",
                "MANAGEMENT_USER",
                user.getId().toString(),
                startedAt,
                "Tenant administrator updated"
        );

        return TenantAdminResponse.from(user);
    }

    @Transactional
    public void deleteTenantAdmin(Long organizationId) {

        long startedAt = System.currentTimeMillis();

        ManagementUser user = getTenantAdminEntity(organizationId);
        managementUserRepository.delete(user);

        auditService.record(user.getOrganization(),
                "DELETE_TENANT_ADMIN",
                "MANAGEMENT_USER",
                user.getId().toString(),
                startedAt,
                "Tenant administrator deleted"
        );
    }

    private ManagementUser getTenantAdminEntity(Long organizationId) {
        getOrganization(organizationId);
        return managementUserRepository.findByOrganizationId(organizationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Tenant administrator not found"));
    }

    private Organization getOrganization(Long id) {
        return organizationRepository.findByIdAndStatusNot(id, OrganizationStatus.DELETED)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Organization not found"));
    }

    private void checkUnique(String name, String slug, Long currentId) {
        if(organizationRepository.existsByNameIgnoreCase(name)) {
            Organization current = currentId == null ?
                    null : organizationRepository.findById(currentId).orElse(null);

            if(current == null || !current.getName().equalsIgnoreCase(name)) {
                throw new ApiException(HttpStatus.CONFLICT, "Organization name already exists");
            }
        }

        if(organizationRepository.existsBySlugIgnoreCase(slug)) {
            Organization current = currentId == null ?
                    null : organizationRepository.findById(currentId).orElse(null);

            if(current == null || !current.getSlug().equalsIgnoreCase(slug)) {
                throw new ApiException(HttpStatus.CONFLICT, "Organization slug already exists");
            }
        }
    }

    @Transactional(readOnly = true)
    public OrganizationResponse getOwnOrganization() {

        return OrganizationResponse.from(tenantContext.getOrganization());
    }

    @Transactional
    public OrganizationResponse updateOwnOrganization(TenantOrganizationRequest request) {

        long startedAt = System.currentTimeMillis();
        Organization organization = tenantContext.getOrganization();

        if(!(organization.getName().equalsIgnoreCase(request.getName()))
                && organizationRepository.existsByNameIgnoreCase(request.getName())) {

            throw new ApiException(HttpStatus.CONFLICT, "Organization name already exists");
        }

        organization.setName(request.getName());
        organization.setUpdatedAt(LocalDateTime.now());

        auditService.record(
                organization,
                "UPDATE_OWN_ORGANIZATION",
                "ORGANIZATION",
                organization.getId().toString(),
                startedAt,
                "Tenant updated its organization name"
        );

        return OrganizationResponse.from(organization);
    }
}
