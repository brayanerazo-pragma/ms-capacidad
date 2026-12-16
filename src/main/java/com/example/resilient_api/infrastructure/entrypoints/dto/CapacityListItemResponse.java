package com.example.resilient_api.infrastructure.entrypoints.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record CapacityListItemResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "1") Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 50, example = "Backend") String name,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 90,
                example = "Desarrollo backend") String description,
        @ArraySchema(schema = @Schema(implementation = TechnologySummaryResponse.class),
                arraySchema = @Schema(requiredMode = Schema.RequiredMode.REQUIRED))
        List<TechnologySummaryResponse> technologies) {
}
