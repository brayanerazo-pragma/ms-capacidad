package com.example.resilient_api.infrastructure.entrypoints.config;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.infrastructure.entrypoints.filter.RouteRoleRule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

import java.util.Set;

@Configuration
public class RouteAuthorizationConfig {
    @Bean
    public RouteRoleRule capacityRegistrationRule() {
        return new RouteRoleRule(HttpMethod.POST, "/capacidades", Set.of("ADMIN"),
                TechnicalMessage.ADMIN_ROLE_REQUIRED);
    }
}
