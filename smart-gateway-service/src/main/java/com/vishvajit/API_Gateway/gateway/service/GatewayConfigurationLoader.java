package com.vishvajit.API_Gateway.gateway.service;

import com.vishvajit.API_Gateway.gateway.client.ManagementApiClient;
import com.vishvajit.API_Gateway.gateway.dto.GatewayRoute;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class GatewayConfigurationLoader implements ApplicationRunner {

    private final ManagementApiClient managementApiClient;
    private final RouteRegistry routeRegistry;

    public GatewayConfigurationLoader(
            ManagementApiClient apiClient,
            RouteRegistry routeRegistry
    ) {
        this.managementApiClient = apiClient;
        this.routeRegistry = routeRegistry;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        fetchLatestUpdates();
    }

    public void  fetchLatestUpdates() {
        List<GatewayRoute> gatewayRoutes = managementApiClient.fetchActiveRoutes();

        routeRegistry.replaceAllRoutes(gatewayRoutes);
    }
}
