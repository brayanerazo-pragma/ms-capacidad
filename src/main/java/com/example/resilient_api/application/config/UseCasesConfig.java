package com.example.resilient_api.application.config;

import com.example.resilient_api.domain.api.CapacityServicePort;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import com.example.resilient_api.domain.usecase.CapacityUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class UseCasesConfig {

        @Bean
        public CapacityServicePort capacityServicePort(
                CapacityPersistencePort capacityPersistencePort,
                TechnologyGateway technologyGateway) {
                return new CapacityUseCase(capacityPersistencePort, technologyGateway);
        }
}
