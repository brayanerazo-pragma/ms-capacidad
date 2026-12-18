package com.example.resilient_api.domain.api;

import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityDeletionOperation;
import com.example.resilient_api.domain.model.CapacityDetailsPage;
import com.example.resilient_api.domain.model.CapacityDetails;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.domain.model.CapacitySort;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.UUID;

public interface CapacityServicePort {
    Mono<Capacity> register(Capacity capacity);
    Mono<CapacityDetailsPage> list(int page, int size, CapacitySort sortBy, SortDirection direction);
    Mono<List<CapacityDetails>> findByIds(List<Long> ids);
    Mono<CapacityDeletionOperation> deleteCapacities(UUID operationId, List<Long> ids);
}
