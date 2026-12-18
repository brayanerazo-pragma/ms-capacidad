package com.example.resilient_api.infrastructure.entrypoints.dto;

public record ErrorResponse(String code, String message, String param) {
}
