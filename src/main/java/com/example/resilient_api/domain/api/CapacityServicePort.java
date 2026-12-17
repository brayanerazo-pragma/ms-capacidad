package com.example.resilient_api.domain.api;

import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityDetailsPage;
import com.example.resilient_api.domain.model.CapacityDetails;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.domain.model.CapacitySort;
import reactor.core.publisher.Mono;
import java.util.List;

public interface CapacityServicePort {
    Mono<Capacity> register(Capacity capacity);
    Mono<CapacityDetailsPage> list(int page, int size, CapacitySort sortBy, SortDirection direction);
    Mono<List<CapacityDetails>> findByIds(List<Long> ids);
}
