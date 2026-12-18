package com.example.resilient_api.infrastructure.entrypoints.config;

import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityRequest;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.ErrorResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityPageResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityListItemResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.TechnologySummaryResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityIdsRequest;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityByIdResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.TechnologyByIdResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityDeletionResponse;
import com.example.resilient_api.infrastructure.entrypoints.dto.CapacityDeletionResultResponse;
import com.example.resilient_api.domain.model.CapacitySort;
import com.example.resilient_api.domain.model.SortDirection;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.ArraySchema;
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
            converters.read(CapacityPageResponse.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(CapacityListItemResponse.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(TechnologySummaryResponse.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(CapacityIdsRequest.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(CapacityByIdResponse.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(TechnologyByIdResponse.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(CapacityDeletionResponse.class).forEach(openApi.getComponents()::addSchemas);
            converters.read(CapacityDeletionResultResponse.class).forEach(openApi.getComponents()::addSchemas);
            openApi.path(CapacityListConstants.CAPACITY_PATH, new PathItem().post(new Operation()
                    .operationId("registrarCapacidad")
                    .tags(List.of("Capacidades"))
                    .summary("Registrar una capacidad")
                    .description("Nombre y descripcion obligatorios; de 3 a 20 IDs positivos, distintos y existentes. "
                            + "Antes de confirmar asociaciones se reservan referencias durables en tecnologia. "
                            + "Si falla la coordinacion, no se confirma el registro y se responde 503; "
                            + "las reservas inciertas se reconcilian sin caducarlas en tecnologia. "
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
            openApi.getPaths().get(CapacityListConstants.CAPACITY_PATH).setGet(new Operation()
                    .operationId("listarCapacidades")
                    .tags(List.of("Capacidades"))
                    .summary("Listar capacidades")
                    .description("Lista capacidades paginadas y ordenadas por nombre o cantidad de tecnologias. "
                            + "X-Role es un control por cabecera, no autenticacion.")
                    .addParametersItem(new Parameter().name("X-Role").in("header").required(true)
                            .description("Una unica cabecera con valor exacto ADMIN")
                            .schema(new StringSchema()._enum(List.of("ADMIN"))))
                    .addParametersItem(new Parameter().name(CapacityListConstants.PAGE_PARAM).in("query").required(false)
                            .description("Pagina base cero; predeterminado 0")
                            .schema(new IntegerSchema().minimum(java.math.BigDecimal.ZERO)._default(CapacityListConstants.DEFAULT_PAGE)))
                    .addParametersItem(new Parameter().name(CapacityListConstants.SIZE_PARAM).in("query").required(false)
                            .description("Tamano de pagina; predeterminado 10, minimo 1 y maximo 100")
                            .schema(new IntegerSchema().minimum(java.math.BigDecimal.ONE)
                                    .maximum(java.math.BigDecimal.valueOf(CapacityListConstants.MAX_SIZE))._default(CapacityListConstants.DEFAULT_SIZE)))
                    .addParametersItem(new Parameter().name(CapacityListConstants.SORT_BY_PARAM).in("query").required(false)
                            .description("Campo de ordenamiento")
                            .schema(new StringSchema()._enum(List.of(CapacitySort.NAME.value(),
                                    CapacitySort.TECHNOLOGY_COUNT.value()))
                                    ._default(CapacitySort.NAME.value())))
                    .addParametersItem(new Parameter().name(CapacityListConstants.DIRECTION_PARAM).in("query").required(false)
                            .description("Direccion de ordenamiento")
                            .schema(new StringSchema()._enum(List.of(SortDirection.ASC.value(),
                                    SortDirection.DESC.value()))._default(SortDirection.ASC.value())))
                    .responses(new ApiResponses()
                            .addApiResponse("200", response("Capacidades paginadas", "CapacityPageResponse"))
                            .addApiResponse("400", response("Parametros invalidos", "ErrorResponse"))
                            .addApiResponse("403", response("Cabecera de rol ausente, invalida o multiple", "ErrorResponse"))
                            .addApiResponse("404", response("Tecnologia asociada inexistente", "ErrorResponse"))
                            .addApiResponse("500", response("Error interno", "ErrorResponse"))
                            .addApiResponse("503", response("Servicio de tecnologias no disponible", "ErrorResponse"))));
            openApi.path(CapacityListConstants.CAPACITY_BY_IDS_PATH, new PathItem().post(new Operation()
                    .operationId("consultarCapacidadesPorIds")
                    .tags(List.of("Capacidades"))
                    .summary("Consultar capacidades por IDs")
                    .description("Recibe de 1 a 100 IDs enteros positivos. Los duplicados se eliminan; "
                            + "las capacidades inexistentes y tecnologias con respuesta 404 se omiten. "
                            + "No se garantiza el orden. X-Role es solo un filtro de cabecera y no autentica.")
                    .addParametersItem(new Parameter().name("X-Role").in("header").required(true)
                            .description("Una unica cabecera con valor exacto ADMIN")
                            .schema(new StringSchema()._enum(List.of("ADMIN"))))
                    .requestBody(new RequestBody().required(true).content(json("CapacityIdsRequest")))
                    .responses(new ApiResponses()
                            .addApiResponse("200", new ApiResponse().description("Capacidades encontradas")
                                    .content(new Content().addMediaType(org.springframework.http.MediaType.APPLICATION_JSON_VALUE,
                                            new MediaType().schema(new ArraySchema()
                                                    .items(new Schema<>().$ref("#/components/schemas/CapacityByIdResponse"))))))
                            .addApiResponse("400", response("Solicitud invalida", "ErrorResponse"))
                            .addApiResponse("403", response("Cabecera de rol ausente o invalida", "ErrorResponse"))
                            .addApiResponse("415", response("Tipo de contenido no soportado", "ErrorResponse"))
                            .addApiResponse("500", response("Error interno", "ErrorResponse"))
                            .addApiResponse("503", response("Servicio de tecnologias no disponible", "ErrorResponse")))));
            openApi.path(CapacityListConstants.CAPACITY_DELETION_PATH, new PathItem().post(new Operation()
                    .operationId("eliminarCapacidades")
                    .tags(List.of("Capacidades"))
                    .summary("Eliminar capacidades y solicitar limpieza de tecnologias")
                    .description("Recibe de 1 a 100 IDs enteros positivos; normaliza duplicados y orden. "
                            + "Una operacion local se identifica por Idempotency-Key y puede repetirse con los "
                            + "mismos IDs para avanzar la limpieza pendiente en ms-tecnologia. "
                            + "X-Role es un control por cabecera, no autenticacion.")
                    .addParametersItem(new Parameter().name("X-Role").in("header").required(true)
                            .description("Una unica cabecera con valor exacto ADMIN")
                            .schema(new StringSchema()._enum(List.of("ADMIN"))))
                    .addParametersItem(new Parameter().name("Idempotency-Key").in("header").required(true)
                            .description("UUID canonico; reutilizarlo solo con los mismos IDs")
                            .schema(new StringSchema().format("uuid")))
                    .requestBody(new RequestBody().required(true).content(json("CapacityIdsRequest")))
                    .responses(new ApiResponses()
                            .addApiResponse("200", response("Eliminacion local y limpieza remota terminadas",
                                    "CapacityDeletionResponse"))
                            .addApiResponse("202", response("Limpieza remota pendiente; repetir con la misma clave e IDs",
                                    "CapacityDeletionResponse"))
                            .addApiResponse("400", response("IDs, clave o cuerpo invalidos", "ErrorResponse"))
                            .addApiResponse("403", response("Cabecera de rol ausente, invalida o multiple", "ErrorResponse"))
                            .addApiResponse("409", response("Clave reutilizada con otros IDs o HU-6B requiere revision",
                                    "ErrorResponse"))
                            .addApiResponse("415", response("Tipo de contenido no soportado", "ErrorResponse"))
                            .addApiResponse("500", response("Error interno", "ErrorResponse"))
                            .addApiResponse("503", response("No se pudo confirmar la transaccion local",
                                    "ErrorResponse")))));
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
