package com.example.resilient_api.infrastructure.entrypoints.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record CapacityByIdResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String nombre,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<TechnologyByIdResponse> tecnologias) {
}
