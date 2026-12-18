package com.example.resilient_api.domain.spi;

import com.example.resilient_api.domain.model.Technology;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.UUID;

public interface TechnologyGateway {
    Mono<Boolean> existsById(Long id);

    Mono<Technology> findById(Long id);

    Mono<Void> reserve(UUID operationId, List<Long> technologyIds);

    Mono<Void> release(UUID operationId, List<Long> technologyIds);

    Mono<Boolean> deleteUnreferenced(UUID operationId, List<Long> technologyIds);
}
