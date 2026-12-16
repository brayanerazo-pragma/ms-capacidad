package com.example.resilient_api.domain.spi;

import reactor.core.publisher.Mono;

public interface TechnologyGateway {
    Mono<Boolean> existsById(Long id);
}
