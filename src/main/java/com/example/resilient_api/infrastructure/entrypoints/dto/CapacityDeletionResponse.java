package com.example.resilient_api.infrastructure.entrypoints.dto;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

public record CapacityDeletionResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID operationId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean pending,
        @ArraySchema(schema = @Schema(implementation = CapacityDeletionResultResponse.class))
        List<CapacityDeletionResultResponse> results) {
}
