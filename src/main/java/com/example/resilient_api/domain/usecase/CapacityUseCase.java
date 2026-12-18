package com.example.resilient_api.domain.usecase;

import com.example.resilient_api.domain.api.CapacityServicePort;
import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityDetails;
import com.example.resilient_api.domain.model.CapacityDetailsPage;
import com.example.resilient_api.domain.model.CapacityDeletionOperation;
import com.example.resilient_api.domain.model.Technology;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.domain.model.CapacitySort;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

public class CapacityUseCase implements CapacityServicePort {
    private static final int CAPACITY_LOOKUP_CONCURRENCY = 4;
    private static final int TECHNOLOGY_LOOKUP_CONCURRENCY = 8;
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

    @Override
    public Mono<CapacityDetailsPage> list(int page, int size, CapacitySort sortBy, SortDirection direction) {
        if (page < 0 || size < 1 || size > 100
                || page > (Integer.MAX_VALUE / size)
                || sortBy == null || direction == null) {
            return Mono.error(new BusinessException(TechnicalMessage.INVALID_PARAMETERS));
        }
        return Mono.defer(() -> capacityPersistence.findPage(page, size, sortBy, direction))
                .flatMap(pageResult -> Flux.fromIterable(pageResult.content())
                        .flatMapSequential(capacity -> Flux.fromIterable(capacity.technologyIds())
                                .flatMap(this::findAvailableTechnology, TECHNOLOGY_LOOKUP_CONCURRENCY)
                                .collectList()
                                .map(technologies -> new CapacityDetails(capacity.id(), capacity.name(),
                                        capacity.description(), technologies)))
                        .collectList()
                        .map(content -> new CapacityDetailsPage(content, pageResult.totalElements())));
    }

    @Override
    public Mono<List<CapacityDetails>> findByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > 100
                || ids.stream().anyMatch(id -> id == null || id <= 0)) {
            return Mono.error(new BusinessException(TechnicalMessage.INVALID_CAPACITY_IDS));
        }
        List<Long> uniqueIds = ids.stream().distinct().toList();
        return Flux.defer(() -> capacityPersistence.findByIds(uniqueIds))
                .flatMap(capacity -> Flux.fromIterable(capacity.technologyIds())
                        .flatMap(this::findAvailableTechnology, TECHNOLOGY_LOOKUP_CONCURRENCY)
                        .collectList()
                        .map(technologies -> new CapacityDetails(capacity.id(), capacity.name(),
                                capacity.description(), technologies)), CAPACITY_LOOKUP_CONCURRENCY)
                .collectList();
    }

    @Override
    public Mono<CapacityDeletionOperation> deleteCapacities(UUID operationId, List<Long> ids) {
        if (operationId == null) {
            return Mono.error(new BusinessException(TechnicalMessage.INVALID_IDEMPOTENCY_KEY));
        }
        if (ids == null || ids.isEmpty() || ids.size() > 100
                || ids.stream().anyMatch(id -> id == null || id <= 0)) {
            return Mono.error(new BusinessException(TechnicalMessage.INVALID_CAPACITY_IDS));
        }
        List<Long> normalizedIds = ids.stream().distinct().sorted().toList();
        return Mono.defer(() -> capacityPersistence.deleteCapacities(operationId, normalizedIds));
    }

    private Mono<Technology> findAvailableTechnology(Long id) {
        return technologyGateway.findById(id)
                .filter(technology -> id.equals(technology.id())
                        && technology.name() != null && !technology.name().isBlank())
                .switchIfEmpty(Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)))
                .onErrorResume(BusinessException.class, error ->
                        error.getTechnicalMessage() == TechnicalMessage.TECHNOLOGY_NOT_FOUND
                                ? Mono.empty() : Mono.error(error));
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
