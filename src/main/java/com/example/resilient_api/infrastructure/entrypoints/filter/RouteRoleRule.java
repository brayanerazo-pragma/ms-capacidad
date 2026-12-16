package com.example.resilient_api.infrastructure.entrypoints.filter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.Objects;
import java.util.Set;

public record RouteRoleRule(HttpMethod method, PathPattern path, Set<String> allowedRoles,
                            TechnicalMessage denialMessage) {
    public RouteRoleRule {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(denialMessage, "denialMessage");
        allowedRoles = Set.copyOf(allowedRoles);
        if (allowedRoles.isEmpty() || allowedRoles.stream().anyMatch(role -> role.isBlank() || role.contains(","))) {
            throw new IllegalArgumentException("A route rule requires nonblank, single-value roles");
        }
    }

    public RouteRoleRule(HttpMethod method, String path, Set<String> allowedRoles, TechnicalMessage denialMessage) {
        this(method, PathPatternParser.defaultInstance.parse(path), allowedRoles, denialMessage);
    }

    public boolean matches(ServerHttpRequest request) {
        return method.equals(request.getMethod()) && path.matches(request.getPath().pathWithinApplication());
    }
}
