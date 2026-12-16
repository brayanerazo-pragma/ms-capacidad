package com.example.resilient_api.infrastructure.entrypoints.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record CapacityPageResponse(
        @ArraySchema(schema = @Schema(implementation = CapacityListItemResponse.class),
                arraySchema = @Schema(requiredMode = Schema.RequiredMode.REQUIRED))
        List<CapacityListItemResponse> content,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "25") long totalElements,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "3") int totalPages,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "0") int page,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "10") int size,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "name") String sortBy,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "asc") String direction) {
}
