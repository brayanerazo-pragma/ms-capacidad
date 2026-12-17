package com.example.resilient_api.infrastructure.entrypoints.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record CapacityIdsRequest(
        @ArraySchema(minItems = 1, maxItems = 100,
                schema = @Schema(type = "integer", format = "int64", minimum = "1"),
                arraySchema = @Schema(requiredMode = Schema.RequiredMode.REQUIRED))
        @JsonDeserialize(contentUsing = StrictLongDeserializer.class)
        List<Long> ids) {
}
