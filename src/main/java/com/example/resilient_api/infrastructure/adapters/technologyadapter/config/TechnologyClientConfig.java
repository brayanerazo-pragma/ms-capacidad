package com.example.resilient_api.infrastructure.adapters.technologyadapter.config;

import com.example.resilient_api.infrastructure.adapters.technologyadapter.TechnologyAdapter;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;

@Configuration
public class TechnologyClientConfig {
    @Bean
    public TechnologyAdapter technologyGateway(
            @Value("${technology-service.base-url:http://localhost:8081}") String baseUrl,
            @Value("${technology-service.timeout:2s}") Duration timeout,
            @Value("${technology-service.retry.max-retries:2}") long maxRetries,
            @Value("${technology-service.retry.backoff:200ms}") Duration retryBackoff,
            @Value("${technology-service.circuit-breaker.sliding-window-size:10}") int windowSize,
            @Value("${technology-service.circuit-breaker.minimum-calls:5}") int minimumCalls,
            @Value("${technology-service.circuit-breaker.failure-rate-threshold:50}") float failureRate,
            @Value("${technology-service.circuit-breaker.open-duration:30s}") Duration openDuration,
            @Value("${technology-service.circuit-breaker.half-open-calls:2}") int halfOpenCalls) {
        CircuitBreaker circuitBreaker = CircuitBreaker.of("technologyService", CircuitBreakerConfig.custom()
                .slidingWindowSize(windowSize)
                .minimumNumberOfCalls(minimumCalls)
                .failureRateThreshold(failureRate)
                .waitDurationInOpenState(openDuration)
                .permittedNumberOfCallsInHalfOpenState(halfOpenCalls)
                .ignoreException(error -> !TechnologyAdapter.isTransientFailure(error))
                .build());
        return new TechnologyAdapter(
                WebClient.builder().baseUrl(baseUrl).build(),
                timeout, circuitBreaker, maxRetries, retryBackoff);
    }
}
