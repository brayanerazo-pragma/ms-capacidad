package com.example.resilient_api.infrastructure.entrypoints.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record CapacityRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 50, example = "Backend")
        String name,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 90, example = "Desarrollo backend")
        String description,
        @ArraySchema(minItems = 3, maxItems = 20, uniqueItems = true,
                schema = @Schema(type = "integer", format = "int64", minimum = "1"),
                arraySchema = @Schema(requiredMode = Schema.RequiredMode.REQUIRED))
        List<Long> technologyIds) {
}
