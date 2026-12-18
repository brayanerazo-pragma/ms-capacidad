package com.example.resilient_api.domain.usecase;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityPage;
import com.example.resilient_api.domain.model.CapacityDeletionOperation;
import com.example.resilient_api.domain.model.CapacitySort;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.domain.model.Technology;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.util.stream.LongStream;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CapacityUseCaseTest {
    private CapacityPersistencePort persistence;
    private TechnologyGateway gateway;
    private CapacityUseCase useCase;

    @BeforeEach
    void setUp() {
        persistence = mock(CapacityPersistencePort.class);
        gateway = mock(TechnologyGateway.class);
        useCase = new CapacityUseCase(persistence, gateway);
    }

    @Test
    void acceptsThreeTechnologiesAndNormalizesInput() {
        Capacity input = new Capacity(99L, "  Backend  ", "  Desarrollo backend  ", java.util.List.of(1L, 2L, 3L));
        Capacity normalized = new Capacity(null, "Backend", "Desarrollo backend", java.util.List.of(1L, 2L, 3L));
        when(persistence.existsByName("Backend")).thenReturn(Mono.just(false));
        when(gateway.existsById(any())).thenReturn(Mono.just(true));
        when(persistence.save(any())).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0)));

        StepVerifier.create(useCase.register(input))
                .expectNext(normalized)
                .verifyComplete();
        verify(persistence).save(normalized);
    }

    @Test
    void acceptsTwentyTechnologies() {
        java.util.List<Long> ids = LongStream.rangeClosed(1, 20).boxed().toList();
        Capacity capacity = new Capacity(null, "Backend", "Desarrollo", ids);
        when(persistence.existsByName("Backend")).thenReturn(Mono.just(false));
        when(gateway.existsById(any())).thenReturn(Mono.just(true));
        when(persistence.save(any())).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0)));

        StepVerifier.create(useCase.register(capacity))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void rejectsUnknownTechnologyAndDuplicateName() {
        Capacity unknown = new Capacity(null, "Backend", "Desarrollo", java.util.List.of(1L, 2L, 99L));
        when(persistence.existsByName("Backend")).thenReturn(Mono.just(false));
        when(gateway.existsById(1L)).thenReturn(Mono.just(true));
        when(gateway.existsById(2L)).thenReturn(Mono.just(true));
        when(gateway.existsById(99L)).thenReturn(Mono.just(false));

        StepVerifier.create(useCase.register(unknown))
                .expectErrorSatisfies(ex -> assertEquals(TechnicalMessage.TECHNOLOGY_NOT_FOUND,
                        ((BusinessException) ex).getTechnicalMessage()))
                .verify();
        verify(persistence, never()).save(any());

        Capacity duplicate = new Capacity(null, "Frontend", "Interfaz", java.util.List.of(1L, 2L, 3L));
        when(persistence.existsByName("Frontend")).thenReturn(Mono.just(true));
        StepVerifier.create(useCase.register(duplicate))
                .expectErrorSatisfies(ex -> assertEquals(TechnicalMessage.CAPACITY_ALREADY_EXISTS,
                        ((BusinessException) ex).getTechnicalMessage()))
                .verify();
        verify(persistence, never()).save(any());
    }

    @Test
    void rejectsNullWithoutAccessingPorts() {
        StepVerifier.create(useCase.register(null))
                .expectErrorSatisfies(ex -> assertEquals(TechnicalMessage.INVALID_CAPACITY_NAME,
                        ((BusinessException) ex).getTechnicalMessage())).verify();
        verifyNoInteractions(persistence, gateway);
    }

    @Test
    void checksDuplicateNameBeforeContactingTechnologies() {
        Capacity capacity = new Capacity(null, "Backend", "Desarrollo", java.util.List.of(1L, 2L, 3L));
        when(persistence.existsByName("Backend")).thenReturn(Mono.just(true));

        Mono<Capacity> result = useCase.register(capacity);
        verifyNoInteractions(persistence, gateway);
        StepVerifier.create(result)
                .expectErrorSatisfies(ex -> assertEquals(TechnicalMessage.CAPACITY_ALREADY_EXISTS,
                        ((BusinessException) ex).getTechnicalMessage()))
                .verify();
        verifyNoInteractions(gateway);
        verify(persistence, never()).save(any());
    }

    @Test
    void waitsForTechnologyValidationBeforeSaving() {
        Capacity capacity = new Capacity(null, "Backend", "Desarrollo", java.util.List.of(1L, 2L, 3L));
        Sinks.One<Boolean> validation = Sinks.one();
        when(persistence.existsByName("Backend")).thenReturn(Mono.just(false));
        when(gateway.existsById(any())).thenReturn(validation.asMono());
        when(persistence.save(capacity)).thenReturn(Mono.just(capacity));

        Mono<Capacity> result = useCase.register(capacity);
        verifyNoInteractions(persistence, gateway);
        StepVerifier.create(result)
                .then(() -> verify(persistence, never()).save(any()))
                .then(() -> validation.tryEmitValue(true))
                .expectNext(capacity)
                .verifyComplete();
        verify(persistence).save(capacity);
    }

    @Test
    void doesNotPersistWhenTechnologyServiceIsUnavailable() {
        Capacity capacity = new Capacity(null, "Backend", "Desarrollo", java.util.List.of(1L, 2L, 3L));
        when(persistence.existsByName("Backend")).thenReturn(Mono.just(false));
        when(gateway.existsById(any())).thenReturn(Mono.error(
                new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)));
        StepVerifier.create(useCase.register(capacity))
                .expectErrorSatisfies(ex -> assertEquals(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE,
                        ((BusinessException) ex).getTechnicalMessage()))
                .verify();
        verify(persistence, never()).save(any());
    }

    @Test
    void listsLazilyAndRejectsOverflowingPageOffsets() {
        when(persistence.findPage(0, 10, CapacitySort.NAME, SortDirection.ASC))
                .thenReturn(Mono.just(new CapacityPage(java.util.List.of(), 0)));

        Mono<com.example.resilient_api.domain.model.CapacityDetailsPage> result =
                useCase.list(0, 10, CapacitySort.NAME, SortDirection.ASC);
        verifyNoInteractions(persistence);

        StepVerifier.create(result)
                .expectNextMatches(page -> page.content().isEmpty() && page.totalElements() == 0)
                .verifyComplete();
        verify(persistence).findPage(0, 10, CapacitySort.NAME, SortDirection.ASC);

        StepVerifier.create(useCase.list(21474837, 100, CapacitySort.NAME, SortDirection.ASC))
                .expectErrorSatisfies(ex -> assertEquals(TechnicalMessage.INVALID_PARAMETERS,
                        ((BusinessException) ex).getTechnicalMessage()))
                .verify();
        verify(persistence, never()).findPage(21474837, 100,
                CapacitySort.NAME, SortDirection.ASC);
    }

    @Test
    void preservesCapacityOrderWhenTechnologyLookupsCompleteOutOfOrder() {
        Capacity first = new Capacity(1L, "A", "Test", java.util.List.of(1L, 2L, 3L));
        Capacity second = new Capacity(2L, "B", "Test", java.util.List.of(4L, 5L, 6L));
        Sinks.One<Technology> delayed = Sinks.one();
        when(persistence.findPage(0, 10, CapacitySort.NAME, SortDirection.ASC))
                .thenReturn(Mono.just(new CapacityPage(java.util.List.of(first, second), 2)));
        when(gateway.findById(any())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            return id == 1L ? delayed.asMono() : Mono.just(new Technology(id, "Technology " + id));
        });

        StepVerifier.create(useCase.list(0, 10, CapacitySort.NAME, SortDirection.ASC))
                .then(() -> delayed.tryEmitValue(new Technology(1L, "Technology 1")))
                .assertNext(page -> assertEquals(java.util.List.of(1L, 2L),
                        page.content().stream().map(capacity -> capacity.id()).toList()))
                .verifyComplete();
    }

    @Test
    void listingOmitsTechnologiesThatNoLongerExistInsteadOfFailingThePage() {
        Capacity capacity = new Capacity(1L, "A", "Test", java.util.List.of(1L, 2L, 3L));
        when(persistence.findPage(0, 10, CapacitySort.NAME, SortDirection.ASC))
                .thenReturn(Mono.just(new CapacityPage(java.util.List.of(capacity), 1)));
        when(gateway.findById(any())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            return id == 2L
                    ? Mono.<Technology>error(new BusinessException(TechnicalMessage.TECHNOLOGY_NOT_FOUND))
                    : Mono.just(new Technology(id, "Technology " + id));
        });

        StepVerifier.create(useCase.list(0, 10, CapacitySort.NAME, SortDirection.ASC))
                .assertNext(page -> {
                    assertEquals(1, page.content().size());
                    assertEquals(java.util.Set.of(1L, 3L), page.content().get(0).technologies().stream()
                            .map(Technology::id).collect(java.util.stream.Collectors.toSet()));
                })
                .verifyComplete();
    }

    @Test
    void listingFailsWithServiceUnavailableWhenTechnologyServiceIsDown() {
        Capacity capacity = new Capacity(1L, "A", "Test", java.util.List.of(1L, 2L, 3L));
        when(persistence.findPage(0, 10, CapacitySort.NAME, SortDirection.ASC))
                .thenReturn(Mono.just(new CapacityPage(java.util.List.of(capacity), 1)));
        when(gateway.findById(any())).thenReturn(
                Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)));

        StepVerifier.create(useCase.list(0, 10, CapacitySort.NAME, SortDirection.ASC))
                .expectErrorSatisfies(ex -> assertEquals(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE,
                        ((BusinessException) ex).getTechnicalMessage()))
                .verify();
    }

    @Test
    void batchLookupIsDeferredAndDeduplicatesIds() {
        when(persistence.findByIds(java.util.List.of(1L, 2L))).thenReturn(Flux.empty());
        var result = useCase.findByIds(java.util.List.of(1L, 1L, 2L));
        verifyNoInteractions(persistence, gateway);
        StepVerifier.create(result).expectNext(java.util.List.of()).verifyComplete();
        verify(persistence).findByIds(java.util.List.of(1L, 2L));
        verifyNoInteractions(gateway);
    }

    @Test
    void deletionNormalizesIdsAndRejectsInvalidRequests() {
        UUID operationId = UUID.randomUUID();
        CapacityDeletionOperation result = new CapacityDeletionOperation(operationId, false, List.of());
        when(persistence.deleteCapacities(operationId, List.of(1L, 2L))).thenReturn(Mono.just(result));

        StepVerifier.create(useCase.deleteCapacities(operationId, List.of(2L, 1L, 2L)))
                .expectNext(result).verifyComplete();
        verify(persistence).deleteCapacities(operationId, List.of(1L, 2L));

        StepVerifier.create(useCase.deleteCapacities(UUID.randomUUID(), List.of(0L)))
                .expectErrorSatisfies(error -> assertEquals(TechnicalMessage.INVALID_CAPACITY_IDS,
                        ((BusinessException) error).getTechnicalMessage())).verify();
        StepVerifier.create(useCase.deleteCapacities(UUID.randomUUID(), List.of()))
                .expectErrorSatisfies(error -> assertEquals(TechnicalMessage.INVALID_CAPACITY_IDS,
                        ((BusinessException) error).getTechnicalMessage())).verify();
        StepVerifier.create(useCase.deleteCapacities(null, List.of(1L)))
                .expectErrorSatisfies(error -> assertEquals(TechnicalMessage.INVALID_IDEMPOTENCY_KEY,
                        ((BusinessException) error).getTechnicalMessage())).verify();
    }
}
