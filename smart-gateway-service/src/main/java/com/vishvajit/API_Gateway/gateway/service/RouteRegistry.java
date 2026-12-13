package com.vishvajit.API_Gateway.gateway.service;

import com.vishvajit.API_Gateway.gateway.dto.CompiledRoute;
import com.vishvajit.API_Gateway.gateway.dto.GatewayRoute;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Service;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class RouteRegistry {

    private final AtomicReference<List<CompiledRoute>> compiledRouteList = new AtomicReference<>(
            Collections.emptyList());

    private final PathPatternParser parser = new PathPatternParser();

    public void replaceAllRoutes(List<GatewayRoute> gatewayRoutes) {

        List<CompiledRoute> compiledRoutes = new ArrayList<>();

        if (gatewayRoutes != null) {
            for (GatewayRoute route : gatewayRoutes) {
                PathPattern pathPattern = parser.parse(route.getPathPattern());

                compiledRoutes.add(new CompiledRoute(
                        route,
                        pathPattern,
                        sourcePrefix(route.getPathPattern())));
            }
        }

        Collections.sort(compiledRoutes, new Comparator<CompiledRoute>() {
            @Override
            public int compare(CompiledRoute first, CompiledRoute second) {
                return PathPattern.SPECIFICITY_COMPARATOR.compare(
                        first.getPathPattern(), second.getPathPattern());
            }
        });

        compiledRouteList.set(Collections.unmodifiableList(compiledRoutes));
    }

    private String sourcePrefix(String pathPattern) {
        int wildcardIndex = pathPattern.indexOf('*');
        int variableIndex = pathPattern.indexOf('{');
        int prefixEnd = pathPattern.length();

        if (wildcardIndex >= 0) {
            prefixEnd = Math.min(prefixEnd, wildcardIndex);
        }
        if (variableIndex >= 0) {
            prefixEnd = Math.min(prefixEnd, variableIndex);
        }

        String prefix = pathPattern.substring(0, prefixEnd);
        while (prefix.length() > 1 && prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        return prefix;
    }

    public Optional<CompiledRoute> findCompiledRoute(String requestPath) {

        PathContainer path = PathContainer.parsePath(requestPath);

        for (CompiledRoute route : compiledRouteList.get()) {
            if (route.getPathPattern().matches(path)) {
                return Optional.of(route);
            }
        }
        return Optional.empty();
    }
}
