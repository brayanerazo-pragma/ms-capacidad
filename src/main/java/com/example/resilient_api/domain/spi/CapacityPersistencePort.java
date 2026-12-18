package com.example.resilient_api.domain.spi;

import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityDeletionOperation;
import com.example.resilient_api.domain.model.CapacityPage;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.domain.model.CapacitySort;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import java.util.List;
import java.util.UUID;

public interface CapacityPersistencePort {
    Mono<Boolean> existsByName(String name);

    Mono<Capacity> save(Capacity capacity);

    Mono<CapacityPage> findPage(int page, int size, CapacitySort sortBy, SortDirection direction);

    Flux<Capacity> findByIds(List<Long> ids);

    Mono<CapacityDeletionOperation> deleteCapacities(UUID operationId, List<Long> ids);
}
