package com.example.resilient_api.infrastructure.entrypoints.config;

import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityRequest;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.ErrorResponse;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class CapacityOpenApiConfig {
    @Bean
    public OpenApiCustomizer capacityOpenApi() {
        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            ModelConverters converters = ModelConverters.getInstance();
            converters.read(CapacityRequest.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(CapacityResponse.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(ErrorResponse.class).forEach(openApi.getComponents()::addSchemas);
            openApi.path("/capacidades", new PathItem().post(new Operation()
                    .operationId("registrarCapacidad")
                    .tags(List.of("Capacidades"))
                    .summary("Registrar una capacidad")
                    .description("Nombre y descripcion obligatorios; de 3 a 20 IDs positivos, distintos y existentes. "
                            + "X-Role es un control por cabecera, no un mecanismo de autenticacion.")
                    .addParametersItem(new Parameter().name("X-Role").in("header").required(true)
                            .description("Una unica cabecera con valor exacto ADMIN")
                            .schema(new StringSchema()._enum(List.of("ADMIN"))))
                    .requestBody(new RequestBody().required(true).content(json("CapacityRequest")))
                    .responses(new ApiResponses()
                            .addApiResponse("201", response("Capacidad registrada", "CapacityResponse"))
                            .addApiResponse("400", response("Solicitud invalida", "ErrorResponse"))
                            .addApiResponse("403", response("Cabecera de rol ausente, invalida o multiple", "ErrorResponse"))
                            .addApiResponse("404", response("Tecnologia inexistente", "ErrorResponse"))
                            .addApiResponse("409", response("Nombre duplicado", "ErrorResponse"))
                            .addApiResponse("415", response("Tipo de contenido no soportado", "ErrorResponse"))
                            .addApiResponse("500", response("Error interno", "ErrorResponse"))
                            .addApiResponse("503", response("Servicio de tecnologias no disponible", "ErrorResponse")))));
        };
    }

    private ApiResponse response(String description, String schemaName) {
        return new ApiResponse().description(description).content(json(schemaName));
    }

    private Content json(String schemaName) {
        return new Content().addMediaType(org.springframework.http.MediaType.APPLICATION_JSON_VALUE,
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + schemaName)));
    }
}
