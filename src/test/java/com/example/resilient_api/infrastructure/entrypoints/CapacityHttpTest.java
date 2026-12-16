package com.example.resilient_api.infrastructure.entrypoints;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.r2dbc.url=r2dbc:mysql://localhost:3306/capacity_test",
        "spring.r2dbc.username=test",
        "spring.r2dbc.password=test",
        "spring.sql.init.mode=never"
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

    private WebTestClient.ResponseSpec post(String body) {
        return client.post().uri("/capacidades").header("X-Role", "ADMIN").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body).exchange();
    }
}
