package com.example.resilient_api.infrastructure.entrypoints;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityPage;
import com.example.resilient_api.domain.model.CapacityDeletionOperation;
import com.example.resilient_api.domain.model.CapacityDeletionResult;
import com.example.resilient_api.domain.model.CapacityDeletionStatus;
import com.example.resilient_api.domain.model.Technology;
import com.example.resilient_api.domain.model.CapacitySort;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.r2dbc.url=r2dbc:mysql://localhost:3306/capacity_test",
        "spring.r2dbc.username=test",
        "spring.r2dbc.password=test",
        "spring.sql.init.mode=never",
        "technology-service.references.scheduling-enabled=false"
})
@AutoConfigureWebTestClient
class CapacityHttpTest {
    @Autowired
    WebTestClient client;

    @MockBean
    CapacityPersistencePort persistence;

    @MockBean
    TechnologyGateway gateway;

    private static final String REQUEST =
            "{\"name\":\"Backend\",\"description\":\"Desarrollo\",\"technologyIds\":[1,2,3]}";

    @BeforeEach
    void setUp() {
        when(persistence.existsByName(anyString())).thenReturn(Mono.just(false));
        when(gateway.existsById(any())).thenReturn(Mono.just(true));
        when(persistence.save(any())).thenAnswer(invocation -> {
            Capacity input = invocation.getArgument(0);
            return Mono.just(new Capacity(7L, input.name(), input.description(), input.technologyIds()));
        });
    }

    @Test
    void servesOpenApiAndSwagger() {
        client.get().uri("/v3/api-docs").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.paths['/capacidades'].post.operationId").isEqualTo("registrarCapacidad")
                .jsonPath("$.paths['/capacidades'].post.responses['201']").exists()
                .jsonPath("$.paths['/capacidades'].post.responses['403']").exists()
                .jsonPath("$.paths['/capacidades'].post.responses['503']").exists()
                .jsonPath("$.paths['/capacidades'].post.parameters[0].name").isEqualTo("X-Role")
                .jsonPath("$.paths['/capacidades'].post.parameters[0].required").isEqualTo(true)
                .jsonPath("$.components.schemas.CapacityRequest.properties.name.maxLength").isEqualTo(50)
                .jsonPath("$.components.schemas.CapacityRequest.properties.description.maxLength").isEqualTo(90)
                .jsonPath("$.components.schemas.CapacityRequest.properties.technologyIds.minItems").isEqualTo(3)
                .jsonPath("$.components.schemas.CapacityRequest.properties.technologyIds.maxItems").isEqualTo(20)
                .jsonPath("$.components.schemas.CapacityRequest.properties.technologyIds.uniqueItems").isEqualTo(true);
        client.get().uri("/v3/api-docs").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.paths['/capacidades'].get.operationId").isEqualTo("listarCapacidades")
                .jsonPath("$.paths['/capacidades'].get.responses['200']").exists()
                .jsonPath("$.paths['/capacidades'].get.responses['400']").exists()
                .jsonPath("$.paths['/capacidades'].get.responses['403']").exists()
                .jsonPath("$.components.schemas.CapacityPageResponse.properties.page.example").isEqualTo(0);

        client.get().uri("/v3/api-docs").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.paths['/capacidades/eliminaciones'].post.operationId").isEqualTo("eliminarCapacidades")
                .jsonPath("$.paths['/capacidades/eliminaciones'].post.responses['200']").exists()
                .jsonPath("$.paths['/capacidades/eliminaciones'].post.responses['202']").exists()
                .jsonPath("$.paths['/capacidades/eliminaciones'].post.responses['409']").exists()
                .jsonPath("$.paths['/capacidades/eliminaciones'].post.parameters[1].name")
                .isEqualTo("Idempotency-Key")
                .jsonPath("$.components.schemas.CapacityDeletionResponse.properties.results").exists();

        String location = client.get().uri("/swagger-ui.html").exchange()
                .expectStatus().is3xxRedirection().returnResult(Void.class)
                .getResponseHeaders().getFirst("Location");
        assertThat(location).isNotBlank();
        client.get().uri(location).exchange().expectStatus().isOk();
    }

    @Test
    void registersWithAdminHeader() {
        post(REQUEST).expectStatus().isCreated().expectBody()
                .json("{\"id\":7,\"name\":\"Backend\",\"description\":\"Desarrollo\",\"technologyIds\":[1,2,3]}", true);
    }

    @Test
    void listsPaginatedCapacityWithTechnologySummaries() {
        Capacity capacity = new Capacity(7L, "Backend", "Desarrollo", List.of(1L, 2L, 3L));
        when(persistence.findPage(0, 10, CapacitySort.NAME, SortDirection.ASC))
                .thenReturn(Mono.just(new CapacityPage(List.of(capacity), 1)));
        when(gateway.findById(1L)).thenReturn(Mono.just(new Technology(1L, "Java")));
        when(gateway.findById(2L)).thenReturn(Mono.just(new Technology(2L, "Spring")));
        when(gateway.findById(3L)).thenReturn(Mono.just(new Technology(3L, "Docker")));

        client.get().uri("/capacidades?page=0&size=10&sortBy=name&direction=asc")
                .header("X-Role", "ADMIN")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.content[0].id").isEqualTo(7)
                .jsonPath("$.content[0].name").isEqualTo("Backend")
                .jsonPath("$.content[0].description").isEqualTo("Desarrollo")
                .jsonPath("$.content[0].technologies[0].id").isEqualTo(1)
                .jsonPath("$.content[0].technologies[0].name").isEqualTo("Java")
                .jsonPath("$.totalElements").isEqualTo(1)
                .jsonPath("$.totalPages").isEqualTo(1)
                .jsonPath("$.page").isEqualTo(0)
                .jsonPath("$.size").isEqualTo(10)
                .jsonPath("$.sortBy").isEqualTo("name")
                .jsonPath("$.direction").isEqualTo("asc");
    }

    @Test
    void rejectsInvalidListingParametersAndMissingAdminRole() {
        client.get().uri("/capacidades?page=-1")
                .header("X-Role", "ADMIN")
                .exchange().expectStatus().isBadRequest();
        client.get().uri("/capacidades?size=101")
                .header("X-Role", "ADMIN")
                .exchange().expectStatus().isBadRequest();
        client.get().uri("/capacidades?sortBy=unknown")
                .header("X-Role", "ADMIN")
                .exchange().expectStatus().isBadRequest();
        client.get().uri("/capacidades")
                .exchange().expectStatus().isForbidden();
    }

    @Test
    void writesBusinessErrorsAndClientErrorsGlobally() {
        post("{\"name\":\"Backend\",\"description\":\"Desarrollo\",\"technologyIds\":[1,1,3]}")
                .expectStatus().isBadRequest().expectBody().jsonPath("$.code").isEqualTo("400")
                .jsonPath("$.param").isEqualTo("technologyIds");
        post("{invalid").expectStatus().isBadRequest().expectBody()
                .jsonPath("$.message").isEqualTo("El cuerpo de la solicitud no es valido");
        client.post().uri("/capacidades").header("X-Role", "ADMIN").contentType(MediaType.TEXT_PLAIN).bodyValue("bad")
                .exchange().expectStatus().isEqualTo(415).expectBody()
                .jsonPath("$.message").isEqualTo("Unsupported Media Type");
        when(persistence.existsByName("Backend")).thenReturn(Mono.just(true));
        post(REQUEST).expectStatus().isEqualTo(409).expectBody()
                .jsonPath("$.code").isEqualTo("409");
    }

    @Test
    void rejectsMissingInvalidAndMultipleRolesBeforeCallingUseCase() {
        client.post().uri("/capacidades").contentType(MediaType.APPLICATION_JSON).bodyValue(REQUEST)
                .exchange().expectStatus().isForbidden().expectBody()
                .jsonPath("$.code").isEqualTo("403")
                .jsonPath("$.message").isEqualTo(TechnicalMessage.ADMIN_ROLE_REQUIRED.getMessage())
                .jsonPath("$.param").isEqualTo("X-Role");
        for (String role : new String[]{"", "PERSONA", "admin", "ADMIN,PERSONA"}) {
            client.post().uri("/capacidades").header("X-Role", role)
                    .contentType(MediaType.APPLICATION_JSON).bodyValue(REQUEST)
                    .exchange().expectStatus().isForbidden();
        }
        client.post().uri("/capacidades").header("X-Role", "ADMIN", "PERSONA")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(REQUEST)
                .exchange().expectStatus().isForbidden();
        verifyNoInteractions(persistence, gateway);
    }

    @Test
    void hidesUnexpectedErrorsAndDistinguishesUnavailableAndMissingTechnology() {
        when(gateway.existsById(1L)).thenReturn(Mono.just(false));
        post(REQUEST).expectStatus().isNotFound().expectBody().jsonPath("$.code").isEqualTo("404");
        when(gateway.existsById(1L)).thenReturn(Mono.error(
                new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)));
        post(REQUEST).expectStatus().isEqualTo(503).expectBody().jsonPath("$.code").isEqualTo("503");
        when(persistence.existsByName("Backend")).thenReturn(Mono.error(new IllegalStateException("private detail")));
        post(REQUEST).expectStatus().is5xxServerError().expectBody()
                .jsonPath("$.message").isEqualTo(TechnicalMessage.INTERNAL_ERROR.getMessage())
                .jsonPath("$.code").isEqualTo("500");
    }

    @Test
    void deletesCapacitiesIdempotentlyAndReportsPendingCleanup() {
        UUID operationId = UUID.randomUUID();
        when(persistence.deleteCapacities(operationId, List.of(1L, 2L)))
                .thenReturn(Mono.just(new CapacityDeletionOperation(operationId, false, List.of(
                        new CapacityDeletionResult(1L, CapacityDeletionStatus.ELIMINADA),
                        new CapacityDeletionResult(2L, CapacityDeletionStatus.INEXISTENTE)))));

        delete("{\"ids\":[2,1,1]}", "ADMIN", operationId.toString())
                .expectStatus().isOk().expectBody()
                .jsonPath("$.operationId").isEqualTo(operationId.toString())
                .jsonPath("$.pending").isEqualTo(false)
                .jsonPath("$.results[0].id").isEqualTo(1)
                .jsonPath("$.results[0].status").isEqualTo("ELIMINADA")
                .jsonPath("$.results[1].status").isEqualTo("INEXISTENTE");
        verify(persistence).deleteCapacities(operationId, List.of(1L, 2L));

        UUID pendingId = UUID.randomUUID();
        when(persistence.deleteCapacities(pendingId, List.of(3L)))
                .thenReturn(Mono.just(new CapacityDeletionOperation(pendingId, true, List.of(
                        new CapacityDeletionResult(3L, CapacityDeletionStatus.PENDIENTE)))));
        delete("{\"ids\":[3]}", "ADMIN", pendingId.toString())
                .expectStatus().isAccepted().expectBody()
                .jsonPath("$.pending").isEqualTo(true)
                .jsonPath("$.results[0].status").isEqualTo("PENDIENTE");
    }

    @Test
    void validatesDeletionKeyIdsAndAuthorization() {
        UUID operationId = UUID.fromString("abcdefab-cdef-4abc-8def-abcdefabcdef");
        delete("{\"ids\":[1]}", "ADMIN")
                .expectStatus().isBadRequest().expectBody().jsonPath("$.param").isEqualTo("Idempotency-Key");
        delete("{\"ids\":[1]}", "ADMIN", operationId.toString().toUpperCase())
                .expectStatus().isBadRequest();
        delete("{\"ids\":[1]}", "ADMIN", operationId.toString(), UUID.randomUUID().toString())
                .expectStatus().isBadRequest();
        delete("{\"ids\":[0]}", "ADMIN", operationId.toString())
                .expectStatus().isBadRequest();
        delete("{\"ids\":[]}", "ADMIN", operationId.toString())
                .expectStatus().isBadRequest();
        delete("{\"ids\":[1]}", null, operationId.toString())
                .expectStatus().isForbidden();
        verifyNoInteractions(persistence, gateway);
    }

    @Test
    void returnsConflictForReusedKeyAndDependencyConflict() {
        UUID operationId = UUID.randomUUID();
        when(persistence.deleteCapacities(operationId, List.of(1L))).thenReturn(Mono.error(
                new BusinessException(TechnicalMessage.IDEMPOTENCY_KEY_REUSED)));
        delete("{\"ids\":[1]}", "ADMIN", operationId.toString())
                .expectStatus().isEqualTo(409).expectBody().jsonPath("$.code").isEqualTo("409");

        UUID conflictId = UUID.randomUUID();
        when(persistence.deleteCapacities(conflictId, List.of(2L))).thenReturn(Mono.error(
                new BusinessException(TechnicalMessage.TECHNOLOGY_REFERENCE_CONFLICT)));
        delete("{\"ids\":[2]}", "ADMIN", conflictId.toString())
                .expectStatus().isEqualTo(409).expectBody().jsonPath("$.code").isEqualTo("409");
    }

    @Test
    void reportsUnconfirmedLocalDeletionAsUnavailable() {
        UUID operationId = UUID.randomUUID();
        when(persistence.deleteCapacities(operationId, List.of(1L))).thenReturn(Mono.error(
                new BusinessException(TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED)));
        delete("{\"ids\":[1]}", "ADMIN", operationId.toString())
                .expectStatus().isEqualTo(503).expectBody().jsonPath("$.code").isEqualTo("503");
    }

    private WebTestClient.ResponseSpec post(String body) {
        return client.post().uri("/capacidades").header("X-Role", "ADMIN").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body).exchange();
    }

    private WebTestClient.ResponseSpec delete(String body, String role, String... operationKeys) {
        WebTestClient.RequestBodySpec request = client.post().uri("/capacidades/eliminaciones")
                .contentType(MediaType.APPLICATION_JSON);
        if (role != null) {
            request.header("X-Role", role);
        }
        request.headers(headers -> {
            for (String key : operationKeys) {
                headers.add("Idempotency-Key", key);
            }
        });
        return request.bodyValue(body).exchange();
    }
}
