package com.example.resilient_api.infrastructure.entrypoints.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record CapacityDeletionResultResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "1") Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                allowableValues = {"ELIMINADA", "INEXISTENTE", "PENDIENTE"}) String status) {
}
