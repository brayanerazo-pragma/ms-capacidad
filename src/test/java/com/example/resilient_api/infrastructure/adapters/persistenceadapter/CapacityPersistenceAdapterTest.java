package com.example.resilient_api.infrastructure.adapters.persistenceadapter;

import com.example.resilient_api.domain.model.CapacitySort;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.entity.CapacityEntity;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.mapper.CapacityEntityMapper;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.repository.CapacityRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.ReactiveTransactionManager;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CapacityPersistenceAdapterTest {
    @Test
    void preservesQueryOrderWhenAssociationsCompleteOutOfOrder() {
        CapacityRepository repository = mock(CapacityRepository.class);
        CapacityPersistenceAdapter adapter = new CapacityPersistenceAdapter(repository,
                mock(ReactiveTransactionManager.class), mock(CapacityEntityMapper.class),
                mock(TechnologyReferenceCoordinator.class));
        Sinks.Many<Long> delayed = Sinks.many().unicast().onBackpressureBuffer();

        when(repository.findPage(10, 20, "name", "asc")).thenReturn(Flux.just(
                new CapacityEntity(1L, "A", "Test"),
                new CapacityEntity(2L, "B", "Test")));
        when(repository.countAll()).thenReturn(Mono.just(22L));
        when(repository.findTechnologyIds(1L)).thenReturn(delayed.asFlux());
        when(repository.findTechnologyIds(2L)).thenReturn(Flux.just(4L, 5L, 6L));

        StepVerifier.create(adapter.findPage(2, 10, CapacitySort.NAME, SortDirection.ASC))
                .then(() -> {
                    delayed.tryEmitNext(1L);
                    delayed.tryEmitNext(2L);
                    delayed.tryEmitNext(3L);
                    delayed.tryEmitComplete();
                })
                .assertNext(page -> {
                    assertEquals(22L, page.totalElements());
                    assertEquals(List.of(1L, 2L), page.content().stream().map(capacity -> capacity.id()).toList());
                })
                .verifyComplete();
    }
}
