package com.example.resilient_api.infrastructure.adapters.technologyadapter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TechnologyAdapterTest {
    private static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(5);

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
