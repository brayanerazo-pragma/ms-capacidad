package com.example.resilient_api.infrastructure.entrypoints.mapper;

import com.example.resilient_api.application.config.MapStructConfig;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityDetailsPage;
import com.example.resilient_api.domain.model.CapacityDetails;
import com.example.resilient_api.domain.model.CapacityDeletionOperation;
import com.example.resilient_api.domain.model.Technology;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityByIdResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.TechnologyByIdResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityRequest;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityDeletionResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityDeletionResultResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityListQuery;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityListItemResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityPageResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.TechnologySummaryResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapStructConfig.class)
public interface CapacityMapper {
    @Mapping(target = "id", ignore = true)
    Capacity toDomain(CapacityRequest request);

    CapacityResponse toResponse(Capacity capacity);

    @Mapping(target = "nombre", source = "name")
    @Mapping(target = "tecnologias", source = "technologies")
    CapacityByIdResponse toByIdResponse(CapacityDetails capacity);

    @Mapping(target = "nombre", source = "name")
    TechnologyByIdResponse toByIdResponse(Technology technology);

    default CapacityDeletionResponse toDeletionResponse(CapacityDeletionOperation operation) {
        return new CapacityDeletionResponse(operation.operationId(), operation.pending(),
                operation.results().stream()
                        .map(result -> new CapacityDeletionResultResponse(result.id(), result.status().name()))
                        .toList());
    }

    default CapacityPageResponse toPageResponse(CapacityDetailsPage page, CapacityListQuery query) {
        java.util.List<CapacityListItemResponse> content = page.content().stream()
                .map(capacity -> new CapacityListItemResponse(
                        capacity.id(),
                        capacity.name(),
                        capacity.description(),
                        capacity.technologies().stream()
                                .map(technology -> new TechnologySummaryResponse(
                                        technology.id(), technology.name()))
                                .toList()))
                .toList();
        int totalPages = (int) ((page.totalElements() + query.size() - 1) / query.size());
        return new CapacityPageResponse(content, page.totalElements(), totalPages,
                query.page(), query.size(), query.sortBy().value(), query.direction().value());
    }
}
