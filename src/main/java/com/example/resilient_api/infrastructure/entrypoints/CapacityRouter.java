package com.example.resilient_api.infrastructure.entrypoints;

import com.example.resilient_api.infrastructure.entrypoints.handler.CapacityHandler;
import com.example.resilient_api.infrastructure.entrypoints.config.CapacityListConstants;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;

import static org.springframework.web.reactive.function.server.RequestPredicates.POST;
import static org.springframework.web.reactive.function.server.RequestPredicates.GET;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

@Configuration
public class CapacityRouter {
    @Bean
    public RouterFunction<ServerResponse> capacityRoutes(CapacityHandler handler) {
        return route(POST(CapacityListConstants.CAPACITY_PATH), handler::register)
                .and(route(GET(CapacityListConstants.CAPACITY_PATH), handler::list))
                .and(route(POST(CapacityListConstants.CAPACITY_BY_IDS_PATH), handler::findByIds))
                .and(route(POST(CapacityListConstants.CAPACITY_DELETION_PATH), handler::delete));
    }
}
