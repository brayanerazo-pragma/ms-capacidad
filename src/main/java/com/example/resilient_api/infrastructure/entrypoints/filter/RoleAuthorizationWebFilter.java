package com.example.resilient_api.infrastructure.entrypoints.filter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.infrastructure.entrypoints.dto.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
public class RoleAuthorizationWebFilter implements WebFilter {
    private final ObjectMapper objectMapper;
    private final List<RouteRoleRule> rules;

    public RoleAuthorizationWebFilter(ObjectMapper objectMapper, List<RouteRoleRule> rules) {
        this.objectMapper = objectMapper;
        this.rules = List.copyOf(rules);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        List<String> roles = exchange.getRequest().getHeaders().get("X-Role");
        for (RouteRoleRule rule : rules) {
            if (rule.matches(exchange.getRequest())
                    && (roles == null || roles.size() != 1 || !rule.allowedRoles().contains(roles.get(0)))) {
                return forbidden(exchange, rule.denialMessage());
            }
        }
        return chain.filter(exchange);
    }

    private Mono<Void> forbidden(ServerWebExchange exchange, TechnicalMessage message) {
        exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return Mono.fromCallable(() -> objectMapper.writeValueAsBytes(
                        new ErrorResponse(message.getCode(), message.getMessage(), message.getParam())))
                .flatMap(bytes -> exchange.getResponse()
                        .writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(bytes))));
    }
}
