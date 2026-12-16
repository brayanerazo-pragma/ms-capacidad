package com.example.resilient_api.domain.usecase;

import com.example.resilient_api.domain.api.CapacityServicePort;
import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

public class CapacityUseCase implements CapacityServicePort {
    private final CapacityPersistencePort capacityPersistence;
    private final TechnologyGateway technologyGateway;

    public CapacityUseCase(CapacityPersistencePort capacityPersistence, TechnologyGateway technologyGateway) {
        this.capacityPersistence = capacityPersistence;
        this.technologyGateway = technologyGateway;
    }

    @Override
    public Mono<Capacity> register(Capacity capacity) {
        return Mono.justOrEmpty(capacity)
                .switchIfEmpty(Mono.error(new BusinessException(TechnicalMessage.INVALID_CAPACITY_NAME)))
                .map(Capacity::forRegistration)
                .flatMap(newCapacity -> validateUniqueName(newCapacity.name())
                        .then(validateTechnologies(newCapacity.technologyIds()))
                        .then(Mono.defer(() -> capacityPersistence.save(newCapacity))));
    }

    private Mono<Void> validateUniqueName(String name) {
        return capacityPersistence.existsByName(name)
                .filter(exists -> !exists)
                .switchIfEmpty(Mono.error(new BusinessException(TechnicalMessage.CAPACITY_ALREADY_EXISTS)))
                .then();
    }

    private Mono<Void> validateTechnologies(List<Long> ids) {
        return Flux.fromIterable(ids)
                .flatMap(technologyGateway::existsById)
                .all(Boolean.TRUE::equals)
                .filter(Boolean::booleanValue)
                .switchIfEmpty(Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_NOT_FOUND)))
                .then();
    }
}
