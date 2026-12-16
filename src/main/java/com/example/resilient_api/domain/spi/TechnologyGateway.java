package com.example.resilient_api.domain.spi;

import com.example.resilient_api.domain.model.Technology;
import reactor.core.publisher.Mono;

public interface TechnologyGateway {
    Mono<Boolean> existsById(Long id);

    Mono<Technology> findById(Long id);
}
