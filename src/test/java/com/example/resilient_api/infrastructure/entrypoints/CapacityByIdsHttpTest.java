package com.example.resilient_api.infrastructure.entrypoints;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.Technology;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "spring.r2dbc.url=r2dbc:mysql://localhost:3306/capacity_test",
        "spring.r2dbc.username=test",
        "spring.r2dbc.password=test",
        "spring.sql.init.mode=never",
        "technology-service.references.scheduling-enabled=false"
})
@AutoConfigureWebTestClient
class CapacityByIdsHttpTest {
    @Autowired WebTestClient client;
    @MockBean CapacityPersistencePort persistence;
    @MockBean TechnologyGateway gateway;

    @Test
    void returnsOnlyFoundCapabilitiesAndOmitsMissingTechnologies() {
        Capacity first = new Capacity(1L, "Backend", "Description", List.of(10L, 11L, 12L));
        Capacity second = new Capacity(2L, "Frontend", "Description", List.of(10L, 11L, 12L));
        when(persistence.findByIds(List.of(1L, 2L, 99L))).thenReturn(Flux.just(first, second));
        when(gateway.findById(10L)).thenReturn(Mono.just(new Technology(10L, "Java")));
        when(gateway.findById(11L)).thenReturn(Mono.error(
                new BusinessException(TechnicalMessage.TECHNOLOGY_NOT_FOUND)));
        when(gateway.findById(12L)).thenReturn(Mono.just(new Technology(12L, "SQL")));

        post("{\"ids\":[1,2,1,99]}", "ADMIN").expectStatus().isOk().expectBody()
                .json("[{\"id\":1,\"nombre\":\"Backend\",\"tecnologias\":[{\"id\":10,\"nombre\":\"Java\"},"
                        + "{\"id\":12,\"nombre\":\"SQL\"}]},{\"id\":2,\"nombre\":\"Frontend\","
                        + "\"tecnologias\":[{\"id\":10,\"nombre\":\"Java\"},{\"id\":12,\"nombre\":\"SQL\"}]}]", false)
                .jsonPath("$.length()").isEqualTo(2)
                .jsonPath("$[0].tecnologias.length()").isEqualTo(2)
                .jsonPath("$[1].tecnologias.length()").isEqualTo(2);
        verify(persistence).findByIds(List.of(1L, 2L, 99L));
    }

    @Test
    void returnsEmptyListWhenNoneExistAndAcceptsBoundary() {
        when(persistence.findByIds(any())).thenReturn(Flux.empty());
        post("{\"ids\":[999]}", "ADMIN").expectStatus().isOk().expectBody().json("[]", true);
        post("{\"ids\":[9223372036854775807]}", "ADMIN").expectStatus().isOk().expectBody().json("[]", true);
        String hundred = IntStream.rangeClosed(1, 100).mapToObj(String::valueOf).collect(Collectors.joining(","));
        post("{\"ids\":[" + hundred + "]}", "ADMIN").expectStatus().isOk().expectBody().json("[]", true);
        verifyNoInteractions(gateway);
    }

    @Test
    void returnsOneCapacity() {
        when(persistence.findByIds(List.of(1L))).thenReturn(Flux.just(
                new Capacity(1L, "Backend", "Description", List.of(10L, 11L, 12L))));
        when(gateway.findById(any())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            return Mono.just(new Technology(id, "Technology " + id));
        });
        post("{\"ids\":[1]}", "ADMIN").expectStatus().isOk().expectBody()
                .jsonPath("$[0].id").isEqualTo(1)
                .jsonPath("$[0].tecnologias.length()").isEqualTo(3);
    }

    @Test
    void rejectsInvalidInputsBeforeQuerying() {
        String tooMany = IntStream.rangeClosed(1, 101).mapToObj(String::valueOf).collect(Collectors.joining(","));
        for (String body : List.of("{}", "{\"ids\":null}", "{\"ids\":[]}", "{\"ids\":[0]}",
                "{\"ids\":[-1]}", "{\"ids\":[null]}", "{\"ids\":[\"1\"]}", "{\"ids\":[1.5]}",
                "{\"ids\":[9223372036854775808]}", "{\"ids\":[1e0]}", "{\"ids\":1}",
                "{\"ids\":[" + tooMany + "]}", "{bad")) {
            post(body, "ADMIN").expectStatus().isBadRequest();
        }
        verifyNoInteractions(persistence, gateway);
    }

    @Test
    void rejectsUnauthorizedRequestsAndHidesFailures() {
        post("{\"ids\":[1]}", null).expectStatus().isForbidden();
        post("{\"ids\":[1]}", "USER").expectStatus().isForbidden();
        client.post().uri("/capacidades/por-ids").headers(headers -> headers.addAll("X-Role", List.of("ADMIN", "USER")))
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"ids\":[1]}").exchange().expectStatus().isForbidden();
        verifyNoInteractions(persistence, gateway);
        when(persistence.findByIds(any())).thenReturn(Flux.error(new IllegalStateException("private database detail")));
        post("{\"ids\":[1]}", "ADMIN").expectStatus().is5xxServerError().expectBody()
                .jsonPath("$.message").isEqualTo(TechnicalMessage.INTERNAL_ERROR.getMessage());
        when(persistence.findByIds(any())).thenReturn(Flux.just(
                new Capacity(1L, "Backend", "Description", List.of(1L, 2L, 3L))));
        when(gateway.findById(any())).thenReturn(Mono.error(
                new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)));
        post("{\"ids\":[1]}", "ADMIN").expectStatus().isEqualTo(503).expectBody()
                .jsonPath("$.code").isEqualTo("503");
    }

    @Test
    void rejectsIncompleteTechnologyResponses() {
        when(persistence.findByIds(any())).thenReturn(Flux.just(
                new Capacity(1L, "Backend", "Description", List.of(1L, 2L, 3L))));
        for (Mono<Technology> result : List.of(
                Mono.<Technology>empty(),
                Mono.just(new Technology(1L, null)),
                Mono.just(new Technology(9L, "Wrong")))) {
            when(gateway.findById(any())).thenReturn(result);
            post("{\"ids\":[1]}", "ADMIN").expectStatus().isEqualTo(503);
        }
    }

    @Test
    void documentsEndpointAndSchemaInOpenApi() {
        client.get().uri("/v3/api-docs").exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.paths['/capacidades/por-ids'].post.operationId").isEqualTo("consultarCapacidadesPorIds")
                .jsonPath("$.paths['/capacidades/por-ids'].post.responses['200'].content['application/json'].schema.type").isEqualTo("array")
                .jsonPath("$.paths['/capacidades/por-ids'].post.responses['503']").exists()
                .jsonPath("$.components.schemas.CapacityIdsRequest.properties.ids.maxItems").isEqualTo(100)
                .jsonPath("$.components.schemas.CapacityByIdResponse.properties.nombre").exists()
                .jsonPath("$.components.schemas.TechnologyByIdResponse.properties.nombre").exists();
    }

    private WebTestClient.ResponseSpec post(String body, String role) {
        WebTestClient.RequestBodySpec request = client.post().uri("/capacidades/por-ids")
                .contentType(MediaType.APPLICATION_JSON);
        if (role != null) {
            request.header("X-Role", role);
        }
        return request.bodyValue(body).exchange();
    }
}
