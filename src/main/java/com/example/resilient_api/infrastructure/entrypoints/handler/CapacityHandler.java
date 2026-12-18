package com.example.resilient_api.infrastructure.entrypoints.handler;

import com.example.resilient_api.domain.api.CapacityServicePort;
import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityRequest;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityListQuery;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityIdsRequest;
import com.example.resilient_api.infrastructure.entrypoints.mapper.CapacityMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CapacityHandler {
    private final CapacityServicePort service;
    private final CapacityMapper mapper;

    public Mono<ServerResponse> register(ServerRequest request) {
        return request.bodyToMono(CapacityRequest.class)
                .switchIfEmpty(Mono.error(
                        new BusinessException(TechnicalMessage.INVALID_REQUEST)
                )).map(mapper::toDomain)
                .flatMap(service::register)
                .map(mapper::toResponse)
                .flatMap(saved -> ServerResponse.status(HttpStatus.CREATED).bodyValue(saved));
    }

    public Mono<ServerResponse> list(ServerRequest request) {
        CapacityListQuery query = CapacityListQuery.from(request);
        return service.list(query.page(), query.size(), query.sortBy(), query.direction())
                .map(result -> mapper.toPageResponse(result, query))
                .flatMap(response -> ServerResponse.ok().bodyValue(response));
    }

    public Mono<ServerResponse> findByIds(ServerRequest request) {
        return request.bodyToMono(CapacityIdsRequest.class)
                .switchIfEmpty(Mono.error(new BusinessException(TechnicalMessage.INVALID_CAPACITY_IDS)))
                .flatMap(body -> service.findByIds(body.ids()))
                .map(capacities -> capacities.stream().map(mapper::toByIdResponse).toList())
                .flatMap(result -> ServerResponse.ok().bodyValue(result));
    }

    public Mono<ServerResponse> delete(ServerRequest request) {
        return Mono.fromSupplier(() -> operationId(request))
                .flatMap(operationId -> request.bodyToMono(CapacityIdsRequest.class)
                        .switchIfEmpty(Mono.error(new BusinessException(TechnicalMessage.INVALID_CAPACITY_IDS)))
                        .flatMap(body -> service.deleteCapacities(operationId, body.ids()))
                        .map(mapper::toDeletionResponse)
                        .flatMap(response -> ServerResponse.status(
                                response.pending() ? HttpStatus.ACCEPTED : HttpStatus.OK).bodyValue(response)));
    }

    private UUID operationId(ServerRequest request) {
        var keys = request.headers().header("Idempotency-Key");
        if (keys.size() != 1) {
            throw new BusinessException(TechnicalMessage.INVALID_IDEMPOTENCY_KEY);
        }
        try {
            UUID id = UUID.fromString(keys.get(0));
            if (!id.toString().equals(keys.get(0))) {
                throw new BusinessException(TechnicalMessage.INVALID_IDEMPOTENCY_KEY);
            }
            return id;
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(TechnicalMessage.INVALID_IDEMPOTENCY_KEY);
        }
    }

}
