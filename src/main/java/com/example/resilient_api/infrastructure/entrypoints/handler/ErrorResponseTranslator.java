package com.example.resilient_api.infrastructure.entrypoints.handler;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.infrastructure.entrypoints.dto.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;

@Component
public class ErrorResponseTranslator {
    public TranslatedError translate(Throwable exception) {
        if (exception instanceof BusinessException business) {
            TechnicalMessage message = business.getTechnicalMessage();
            HttpStatus status = switch (message) {
                case CAPACITY_ALREADY_EXISTS -> HttpStatus.CONFLICT;
                case IDEMPOTENCY_KEY_REUSED, TECHNOLOGY_REFERENCE_CONFLICT -> HttpStatus.CONFLICT;
                case TECHNOLOGY_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case TECHNOLOGY_SERVICE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
                case CAPACITY_DELETION_UNCONFIRMED -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.BAD_REQUEST;
            };
            return new TranslatedError(status,
                    new ErrorResponse(message.getCode(), message.getMessage(), message.getParam()));
        }
        if (exception instanceof ServerWebInputException) {
            return new TranslatedError(HttpStatus.BAD_REQUEST,
                    new ErrorResponse("400", "El cuerpo de la solicitud no es valido", ""));
        }
        if (exception instanceof ResponseStatusException response && response.getStatusCode().is4xxClientError()) {
            HttpStatusCode status = response.getStatusCode();
            HttpStatus standard = HttpStatus.resolve(status.value());
            return new TranslatedError(status, new ErrorResponse(String.valueOf(status.value()),
                    standard == null ? "Client error" : standard.getReasonPhrase(), ""));
        }
        TechnicalMessage message = TechnicalMessage.INTERNAL_ERROR;
        return new TranslatedError(HttpStatus.INTERNAL_SERVER_ERROR,
                new ErrorResponse(message.getCode(), message.getMessage(), message.getParam()));
    }

    public record TranslatedError(HttpStatusCode status, ErrorResponse body) {
    }
}
