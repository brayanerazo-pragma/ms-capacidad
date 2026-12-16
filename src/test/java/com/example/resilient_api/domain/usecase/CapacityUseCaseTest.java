package com.example.resilient_api.domain.usecase;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.util.stream.LongStream;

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
}
