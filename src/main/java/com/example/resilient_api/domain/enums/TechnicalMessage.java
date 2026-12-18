package com.example.resilient_api.domain.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Getter
public enum TechnicalMessage {

    INTERNAL_ERROR("500","Something went wrong, please try again", ""),
    INTERNAL_ERROR_IN_ADAPTERS("PRC501","Something went wrong in adapters, please try again", ""),
    INVALID_REQUEST("400", "Bad Request, please verify data", ""),
    INVALID_PARAMETERS(INVALID_REQUEST.getCode(), "Bad Parameters, please verify data", ""),
    INVALID_CAPACITY_IDS("400", "Se requieren entre 1 y 100 IDs de capacidades positivos", "ids"),
    INVALID_IDEMPOTENCY_KEY("400", "Se requiere un Idempotency-Key UUID canonico", "Idempotency-Key"),
    IDEMPOTENCY_KEY_REUSED("409", "El Idempotency-Key ya fue usado con otros IDs", "Idempotency-Key"),
    TECHNOLOGY_REFERENCE_CONFLICT("409", "La limpieza de tecnologias requiere revision", ""),
    CAPACITY_DELETION_UNCONFIRMED("503", "No se pudo confirmar la eliminacion local", ""),
    INVALID_MESSAGE_ID("404", "Invalid Message ID, please verify", "messageId"),
    UNSUPPORTED_OPERATION("501", "Method not supported, please try again", ""),
    INVALID_CAPACITY_NAME("400", "El nombre de la capacidad es obligatorio y no puede superar 50 caracteres", "name"),
    INVALID_CAPACITY_DESCRIPTION("400", "La descripcion de la capacidad es obligatoria y no puede superar 90 caracteres", "description"),
    INVALID_TECHNOLOGY_COUNT("400", "Una capacidad debe tener entre 3 y 20 tecnologias", "technologyIds"),
    DUPLICATE_OR_INVALID_TECHNOLOGY("400", "Las tecnologias deben ser únicas y tener identificadores válidos", "technologyIds"),
    CAPACITY_ALREADY_EXISTS("409", "Ya existe una capacidad con ese nombre", "name"),
    ADMIN_ROLE_REQUIRED("403", "Se requiere el rol ADMIN para registrar capacidades", "X-Role"),
    TECHNOLOGY_NOT_FOUND("404", "Una tecnología asociada no existe", "technologyIds"),
    TECHNOLOGY_SERVICE_UNAVAILABLE("503", "El servicio de tecnologias no está disponible", "");

    private final String code;
    private final String message;
    private final String param;
}