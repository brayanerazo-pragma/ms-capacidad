package com.example.resilient_api.infrastructure.adapters.technologyadapter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Technology;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TechnologyAdapterTest {
    private static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(5);

    @Test
    void coordinatesReferencesWithStableKeysAndOnlyAccepts204() {
        UUID id = UUID.randomUUID();
        TechnologyAdapter adapter = adapter(request -> {
            assertEquals(HttpMethod.PUT, request.method());
            assertEquals(id.toString(), request.headers().getFirst("Idempotency-Key"));
            assertEquals("ADMIN", request.headers().getFirst("X-Role"));
            return response(204);
        }, breaker(5), 0, Duration.ofSeconds(1));
        StepVerifier.create(adapter.reserve(id, List.of(1L))).verifyComplete();
        StepVerifier.create(adapter.release(id, List.of(1L))).verifyComplete();
        TechnologyAdapter unexpectedSuccess = adapter(request -> response(200), breaker(5), 0, Duration.ofSeconds(1));
        StepVerifier.create(unexpectedSuccess.reserve(id, List.of(1L))).expectError(BusinessException.class)
                .verify(VERIFY_TIMEOUT);
    }

    @Test
    void keeps202PendingAndValidatesTerminalDeletionResults() {
        UUID id = UUID.randomUUID();
        TechnologyAdapter pending = adapter(request -> {
            assertEquals("/tecnologias/eliminaciones", request.url().getPath());
            assertEquals(id.toString(), request.headers().getFirst("Idempotency-Key"));
            return Mono.just(ClientResponse.create(HttpStatusCode.valueOf(202))
                    .header("Content-Type", "application/json")
                    .body("{\"operationId\":\"" + id + "\",\"pending\":true,"
                            + "\"results\":[{\"id\":1,\"status\":\"PENDIENTE\"}]}").build());
        }, breaker(5), 0, Duration.ofSeconds(1));
        StepVerifier.create(pending.deleteUnreferenced(id, List.of(1L))).expectNext(false).verifyComplete();
        TechnologyAdapter completed = adapter(request -> jsonResponse("{\"operationId\":\"" + id
                + "\",\"pending\":false,\"results\":[{\"id\":1,\"status\":\"ELIMINADA\"}]}"),
                breaker(5), 0, Duration.ofSeconds(1));
        StepVerifier.create(completed.deleteUnreferenced(id, List.of(1L))).expectNext(true).verifyComplete();
        StepVerifier.create(completed.deleteUnreferenced(id, List.of(2L))).expectError(BusinessException.class)
                .verify(VERIFY_TIMEOUT);
        StepVerifier.create(completed.deleteUnreferenced(UUID.randomUUID(), List.of(1L)))
                .expectError(BusinessException.class).verify(VERIFY_TIMEOUT);
    }

    @Test
    void doesNotRetryTechnologyDeletionConflicts() {
        AtomicInteger calls = new AtomicInteger();
        TechnologyAdapter adapter = adapter(request -> response(calls.incrementAndGet() == 1 ? 409 : 200),
                breaker(5), 2, Duration.ofSeconds(1));
        StepVerifier.create(adapter.deleteUnreferenced(UUID.randomUUID(), List.of(1L)))
                .expectErrorSatisfies(error -> assertEquals(TechnicalMessage.TECHNOLOGY_REFERENCE_CONFLICT,
                        ((BusinessException) error).getTechnicalMessage()))
                .verify(VERIFY_TIMEOUT);
        assertEquals(1, calls.get());
    }

    @Test
    void retriesTransientServerFailureAndPreservesRequestContract() {
        AtomicInteger calls = new AtomicInteger();
        TechnologyAdapter adapter = adapter(request -> {
            assertEquals(HttpMethod.GET, request.method());
            assertEquals("/tecnologias/7", request.url().getPath());
            assertEquals("ADMIN", request.headers().getFirst("X-Role"));
            return response(calls.incrementAndGet() < 3 ? 503 : 200);
        }, breaker(5), 2, Duration.ofSeconds(1));

        StepVerifier.create(adapter.existsById(7L)).expectNext(true).expectComplete().verify(VERIFY_TIMEOUT);
        assertEquals(3, calls.get());
    }

    @Test
    void doesNotRetryMissingOrForbiddenTechnology() {
        AtomicInteger calls = new AtomicInteger();
        CircuitBreaker breaker = breaker(5);
        TechnologyAdapter adapter = adapter(request -> response(calls.incrementAndGet() == 1 ? 404 : 403),
                breaker, 2, Duration.ofSeconds(1));
        StepVerifier.create(adapter.existsById(1L)).expectNext(false).expectComplete().verify(VERIFY_TIMEOUT);
        assertUnavailable(adapter.existsById(2L));
        assertEquals(2, calls.get());
        assertEquals(0, breaker.getMetrics().getNumberOfFailedCalls());
    }

    @Test
    void retriesConnectionErrorsAndTimeoutsThenReturnsUnavailable() {
        AtomicInteger calls = new AtomicInteger();
        TechnologyAdapter connectionFailure = adapter(request -> {
            calls.incrementAndGet();
            return Mono.error(new WebClientRequestException(new java.io.IOException("connection refused"),
                    HttpMethod.GET, URI.create("http://localhost/tecnologias/1"),
                    new org.springframework.http.HttpHeaders()));
        }, breaker(5), 2, Duration.ofSeconds(1));
        assertUnavailable(connectionFailure.existsById(1L));
        assertEquals(3, calls.get());

        AtomicInteger timeoutCalls = new AtomicInteger();
        TechnologyAdapter timeout = adapter(request -> {
            timeoutCalls.incrementAndGet();
            return Mono.never();
        }, breaker(5), 1, Duration.ofMillis(20));
        assertUnavailable(timeout.existsById(1L));
        assertEquals(2, timeoutCalls.get());
    }

    @Test
    void recordsOneCircuitFailureAfterExhaustingServerRetries() {
        AtomicInteger calls = new AtomicInteger();
        CircuitBreaker breaker = breaker(5);
        TechnologyAdapter adapter = adapter(request -> {
            calls.incrementAndGet();
            return response(503);
        }, breaker, 2, Duration.ofSeconds(1));
        assertUnavailable(adapter.existsById(1L));
        assertEquals(3, calls.get());
        assertEquals(1, breaker.getMetrics().getNumberOfFailedCalls());
    }

    @Test
    void opensCircuitAfterFinalFailuresAndRecoversInHalfOpen() {
        AtomicInteger calls = new AtomicInteger();
        CircuitBreaker breaker = breaker(2);
        TechnologyAdapter adapter = adapter(request -> response(calls.incrementAndGet() <= 2 ? 500 : 200),
                breaker, 0, Duration.ofSeconds(1));
        assertUnavailable(adapter.existsById(1L));
        assertUnavailable(adapter.existsById(1L));
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
        assertUnavailable(adapter.existsById(1L));
        assertEquals(2, calls.get());
        breaker.transitionToHalfOpenState();
        StepVerifier.create(adapter.existsById(1L)).expectNext(true).expectComplete().verify(VERIFY_TIMEOUT);
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
    }

    @Test
    void batchLookupRetriesTransientFailuresAndReturnsTechnology() {
        AtomicInteger calls = new AtomicInteger();
        TechnologyAdapter adapter = adapter(request -> calls.incrementAndGet() < 3
                ? response(503) : jsonResponse("{\"id\":7,\"nombre\":\"Java\",\"descripcion\":\"Lenguaje\"}"),
                breaker(5), 2, Duration.ofSeconds(1));
        StepVerifier.create(adapter.findById(7L))
                .expectNext(new Technology(7L, "Java")).expectComplete().verify(VERIFY_TIMEOUT);
        assertEquals(3, calls.get());
    }

    @Test
    void batchLookupReports404AndUnavailableResponses() {
        TechnologyAdapter missing = adapter(request -> response(404), breaker(5), 0, Duration.ofSeconds(1));
        StepVerifier.create(missing.findById(7L)).expectErrorSatisfies(error ->
                assertEquals(TechnicalMessage.TECHNOLOGY_NOT_FOUND,
                        ((BusinessException) error).getTechnicalMessage())).verify(VERIFY_TIMEOUT);
        TechnologyAdapter invalid = adapter(request -> jsonResponse("{bad"), breaker(5), 0, Duration.ofSeconds(1));
        StepVerifier.create(invalid.findById(7L)).expectErrorSatisfies(error ->
                assertEquals(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE,
                        ((BusinessException) error).getTechnicalMessage())).verify(VERIFY_TIMEOUT);
        AtomicInteger calls = new AtomicInteger();
        TechnologyAdapter timeout = adapter(request -> {
            calls.incrementAndGet();
            return Mono.never();
        }, breaker(5), 1, Duration.ofMillis(20));
        StepVerifier.create(timeout.findById(7L)).expectErrorSatisfies(error ->
                assertEquals(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE,
                        ((BusinessException) error).getTechnicalMessage())).verify(VERIFY_TIMEOUT);
        assertEquals(2, calls.get());
    }

    private static Mono<ClientResponse> jsonResponse(String body) {
        return Mono.just(ClientResponse.create(HttpStatusCode.valueOf(200))
                .header("Content-Type", "application/json").body(body).build());
    }

    private static Mono<ClientResponse> response(int status) {
        return Mono.just(ClientResponse.create(HttpStatusCode.valueOf(status)).build());
    }

    private static TechnologyAdapter adapter(ExchangeFunction exchange, CircuitBreaker breaker,
                                             long retries, Duration timeout) {
        return new TechnologyAdapter(WebClient.builder().baseUrl("http://localhost")
                .exchangeFunction(exchange).build(), timeout, breaker, retries, Duration.ofMillis(1));
    }

    private static CircuitBreaker breaker(int minimumCalls) {
        return CircuitBreaker.of("test", CircuitBreakerConfig.custom()
                .slidingWindowSize(minimumCalls).minimumNumberOfCalls(minimumCalls)
                .failureRateThreshold(50).permittedNumberOfCallsInHalfOpenState(1)
                .ignoreException(error -> !TechnologyAdapter.isTransientFailure(error)).build());
    }

    private static void assertUnavailable(Mono<Boolean> result) {
        StepVerifier.create(result).expectErrorSatisfies(error ->
                assertEquals(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE,
                        ((BusinessException) error).getTechnicalMessage())).verify(VERIFY_TIMEOUT);
    }
}
