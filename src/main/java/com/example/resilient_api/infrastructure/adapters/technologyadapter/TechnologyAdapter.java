package com.example.resilient_api.infrastructure.adapters.technologyadapter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import com.example.resilient_api.domain.model.Technology;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.core.codec.DecodingException;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.web.reactive.function.UnsupportedMediaTypeException;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

public class TechnologyAdapter implements TechnologyGateway {
    public static final String X_ROLE = "X-Role";
    public static final String ADMIN = "ADMIN";
    private final WebClient webClient;
    private final Duration timeout;
    private final CircuitBreaker circuitBreaker;
    private final long maxRetries;
    private final Duration retryBackoff;

    public TechnologyAdapter(WebClient webClient, Duration timeout, CircuitBreaker circuitBreaker,
                             long maxRetries, Duration retryBackoff) {
        this.webClient = webClient;
        this.timeout = timeout;
        this.circuitBreaker = circuitBreaker;
        this.maxRetries = maxRetries;
        this.retryBackoff = retryBackoff;
    }

    @Override
    public Mono<Boolean> existsById(Long id) {
        return webClient.get()
                .uri("/tecnologias/{id}", id)
                .header(X_ROLE, ADMIN)
                .exchangeToMono(response -> {
                    if (response.statusCode().value() == 404) {
                        return Mono.just(false);
                    }
                    if (response.statusCode().is2xxSuccessful()) {
                        return Mono.just(true);
                    }
                    return response.createException().flatMap(Mono::error);
                })
                .timeout(timeout)
                .retryWhen(Retry.backoff(maxRetries, retryBackoff)
                        .filter(TechnologyAdapter::isTransientFailure)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(TechnologyAdapter::isDependencyFailure,
                        error -> new BusinessException(error, TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE));
    }

    @Override
    public Mono<Technology> findById(Long id) {
        return webClient.get()
                .uri("/tecnologias/{id}", id)
                .header(X_ROLE, ADMIN)
                .exchangeToMono(response -> {
                    if (response.statusCode().value() == 404) {
                        return Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_NOT_FOUND));
                    }

                    if (response.statusCode().is2xxSuccessful()) {
                        return response.bodyToMono(TechnologyResponse.class)
                                .map(body -> new Technology(body.id(), body.nombre()));
                    }
                    return response.createException().flatMap(Mono::error);
                })
                .timeout(timeout)
                .retryWhen(Retry.backoff(maxRetries, retryBackoff)
                        .filter(TechnologyAdapter::isTransientFailure)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(error -> isDependencyFailure(error) || error instanceof DecodingException
                                || error instanceof UnsupportedMediaTypeException
                                || error instanceof DataBufferLimitException,
                        error -> new BusinessException(error, TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE));
    }

    private record TechnologyResponse(Long id, String nombre) {
    }

    @Override
    public Mono<Void> reserve(UUID operationId, List<Long> technologyIds) {
        return coordinate(operationId, technologyIds, false);
    }

    @Override
    public Mono<Void> release(UUID operationId, List<Long> technologyIds) {
        return coordinate(operationId, technologyIds, true);
    }

    private Mono<Void> coordinate(UUID operationId, List<Long> ids, boolean release) {
        String path = "/tecnologias/referencias/{operationId}" + (release ? "/liberacion" : "");
        return webClient.put().uri(path, operationId)
                .header(X_ROLE, ADMIN).header("Idempotency-Key", operationId.toString())
                .bodyValue(new ReferenceRequest(ids))
                .exchangeToMono(response -> response.statusCode().value() == 204
                        ? response.releaseBody()
                        : response.createException().flatMap(Mono::error))
                .timeout(timeout)
                .retryWhen(Retry.backoff(maxRetries, retryBackoff)
                        .filter(TechnologyAdapter::isTransientFailure)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(TechnologyAdapter::isDependencyFailure,
                        error -> new BusinessException(error, TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE));
    }

    private record ReferenceRequest(List<Long> ids) { }

    @Override
    public Mono<Boolean> deleteUnreferenced(UUID operationId, List<Long> technologyIds) {
        return webClient.post().uri("/tecnologias/eliminaciones")
                .header(X_ROLE, ADMIN).header("Idempotency-Key", operationId.toString())
                .bodyValue(new ReferenceRequest(technologyIds))
                .exchangeToMono(response -> {
                    int status = response.statusCode().value();
                    if (status == 409) {
                        return response.releaseBody().then(Mono.error(
                                new BusinessException(TechnicalMessage.TECHNOLOGY_REFERENCE_CONFLICT)));
                    }
                    if (status != 200 && status != 202) {
                        return response.createException().flatMap(Mono::error);
                    }
                    return response.bodyToMono(DeletionResponse.class)
                            .switchIfEmpty(Mono.error(
                                    new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)))
                            .flatMap(body -> {
                                boolean valid = operationId.equals(body.operationId()) && body.pending() != null
                                        && body.results() != null && body.results().size() == technologyIds.size()
                                        && body.results().stream().allMatch(item -> item != null && item.id() != null
                                                && item.status() != null
                                                && (status == 202 ? "PENDIENTE".equals(item.status())
                                                : List.of("ELIMINADA", "CONSERVADA").contains(item.status())))
                                        && body.results().stream().map(DeletionResult::id).distinct().sorted().toList()
                                        .equals(technologyIds.stream().distinct().sorted().toList())
                                        && body.pending() == (status == 202);
                                return valid ? Mono.just(status == 200) : Mono.error(
                                        new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE));
                            });
                })
                .timeout(timeout)
                .retryWhen(Retry.backoff(maxRetries, retryBackoff)
                        .filter(TechnologyAdapter::isTransientFailure)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .onErrorMap(error -> isDependencyFailure(error) || error instanceof DecodingException
                                || error instanceof UnsupportedMediaTypeException || error instanceof DataBufferLimitException,
                        error -> new BusinessException(error, TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE));
    }

    private record DeletionResponse(UUID operationId, Boolean pending, List<DeletionResult> results) { }

    private record DeletionResult(Long id, String status) { }

    public static boolean isTransientFailure(Throwable error) {
        return error instanceof TimeoutException
                || error instanceof WebClientRequestException
                || (error instanceof WebClientResponseException response
                    && response.getStatusCode().is5xxServerError());
    }

    private static boolean isDependencyFailure(Throwable error) {
        return isTransientFailure(error)
                || error instanceof WebClientResponseException
                || error instanceof CallNotPermittedException;
    }
}
