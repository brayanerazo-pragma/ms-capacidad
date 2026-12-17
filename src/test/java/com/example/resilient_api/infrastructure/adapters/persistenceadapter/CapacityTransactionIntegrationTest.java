package com.example.resilient_api.infrastructure.adapters.persistenceadapter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.repository.CapacityRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "CAPACITY_MYSQL_INTEGRATION_TEST", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CapacityTransactionIntegrationTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    CapacityPersistenceAdapter persistence;

    @Autowired
    DatabaseClient database;

    @Autowired
    CapacityRepository repository;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> required("CAPACITY_TEST_DB_URL"));
        registry.add("spring.r2dbc.username", () -> required("CAPACITY_TEST_DB_USERNAME"));
        registry.add("spring.r2dbc.password", () -> required("CAPACITY_TEST_DB_PASSWORD"));
        registry.add("spring.sql.init.mode", () -> "always");
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required test environment variable: " + name);
        }
        return value;
    }

    @Test
    void commitsCapacityAndAllAssociations() {
        Capacity capacity = new Capacity(null, "Commit-" + UUID.randomUUID(), "Test", List.of(1L, 2L, 3L));
        StepVerifier.create(persistence.save(capacity).flatMap(saved ->
                database.sql("SELECT COUNT(*) AS total FROM capacidad_tecnologias WHERE capacity_id = :id")
                        .bind("id", saved.id())
                        .map((row, metadata) -> row.get("total", Long.class)).one()))
                .expectNext(3L).expectComplete().verify(TIMEOUT);
    }

    @Test
    void rollsBackCapacityAndEarlierAssociationsWhenThirdInsertFails() {
        String trigger = "test_fail_" + UUID.randomUUID().toString().replace("-", "");
        String name = "Rollback-" + UUID.randomUUID();
        Capacity capacity = new Capacity(null, name, "Test", List.of(1L, 2L, 987654321L));
        Mono<Void> createTrigger = database.sql("CREATE TRIGGER " + trigger
                        + " BEFORE INSERT ON capacidad_tecnologias FOR EACH ROW "
                        + "BEGIN IF NEW.technology_id = 987654321 THEN "
                        + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced failure'; END IF; END")
                .fetch().rowsUpdated().then();
        Mono<Void> dropTrigger = database.sql("DROP TRIGGER " + trigger).fetch().rowsUpdated().then();

        StepVerifier.create(createTrigger.then(Mono.defer(() -> persistence.save(capacity)
                        .then(Mono.<Void>error(new AssertionError("Expected association insert to fail")))
                        .onErrorResume(DataAccessException.class, error -> Mono.empty())
                        .then(countCapacities(name))
                        .flatMap(count -> {
                            assertThat(count).isZero();
                            return countOrphanAssociations();
                        })
                        .onErrorResume(error -> dropTrigger.then(Mono.error(error)))
                        .flatMap(count -> dropTrigger.thenReturn(count)))))
                .expectNext(0L).expectComplete().verify(TIMEOUT);
    }

    @Test
    void uniqueConstraintRejectsConcurrentNames() {
        Capacity capacity = new Capacity(null, "Concurrent-" + UUID.randomUUID(), "Test", List.of(1L, 2L, 3L));
        StepVerifier.create(Flux.range(0, 8)
                        .flatMap(index -> persistence.save(capacity).map(saved -> true)
                                .onErrorResume(BusinessException.class, error -> {
                                    assertThat(error.getTechnicalMessage()).isEqualTo(TechnicalMessage.CAPACITY_ALREADY_EXISTS);
                                    return Mono.just(false);
                                }), 8)
                        .collectList())
                .assertNext(results -> assertThat(results).hasSize(8).filteredOn(Boolean::booleanValue).hasSize(1))
                .expectComplete().verify(TIMEOUT);
        StepVerifier.create(countCapacities(capacity.name())).expectNext(1L).expectComplete().verify(TIMEOUT);
    }

    @Test
    void ordersAndPaginatesUsingBoundParameters() {
        String prefix = "Page-" + UUID.randomUUID();
        Mono<Void> test = Mono.usingWhen(Mono.just(prefix), name ->
                Flux.concat(
                        persistence.save(new Capacity(null, name + "-A", "Test", List.of(1L, 2L, 3L, 4L))),
                        persistence.save(new Capacity(null, name + "-B", "Test", List.of(1L, 2L, 3L))),
                        persistence.save(new Capacity(null, name + "-C", "Test", List.of(1L, 2L, 3L, 4L))))
                        .collectList()
                        .flatMap(saved -> {
                            List<Long> ids = saved.stream().map(Capacity::id).toList();
                            return Mono.when(
                                    assertOrder(ids, "name", "asc", List.of(ids.get(0), ids.get(1), ids.get(2))),
                                    assertOrder(ids, "name", "desc", List.of(ids.get(2), ids.get(1), ids.get(0))),
                                    assertOrder(ids, "technologyCount", "asc", List.of(ids.get(1), ids.get(0), ids.get(2))),
                                    assertOrder(ids, "technologyCount", "desc", List.of(ids.get(0), ids.get(2), ids.get(1))),
                                    assertOffset());
                        }), name -> database.sql("DELETE FROM capacidades WHERE name LIKE :prefix")
                        .bind("prefix", name + "-%").fetch().rowsUpdated().then());

        StepVerifier.create(test).expectComplete().verify(TIMEOUT);
    }

    @Test
    void findsExistingCapacitiesByIdsWithAssociations() {
        String prefix = "Batch-" + UUID.randomUUID();
        Mono<Void> test = Mono.usingWhen(Mono.just(prefix), name ->
                        Flux.concat(
                                        persistence.save(new Capacity(null, name + "-A", "Test", List.of(1L, 2L, 3L))),
                                        persistence.save(new Capacity(null, name + "-B", "Test", List.of(4L, 5L, 6L))))
                                .collectList()
                                .flatMap(saved -> persistence.findByIds(List.of(saved.get(0).id(), saved.get(1).id(),
                                                Long.MAX_VALUE))
                                        .collectList()
                                        .doOnNext(found -> {
                                            assertThat(found).containsExactlyInAnyOrderElementsOf(saved);
                                        }).then()),
                name -> database.sql("DELETE FROM capacidades WHERE name LIKE :prefix")
                        .bind("prefix", name + "-%").fetch().rowsUpdated().then());
        StepVerifier.create(test).expectComplete().verify(TIMEOUT);
    }

    private Mono<Void> assertOrder(List<Long> ids, String sortBy, String direction, List<Long> expected) {
        return repository.findPage(Integer.MAX_VALUE, 0, sortBy, direction)
                .map(entity -> entity.getId())
                .filter(ids::contains)
                .collectList()
                .doOnNext(actual -> assertThat(actual).isEqualTo(expected))
                .then();
    }

    private Mono<Void> assertOffset() {
        return Mono.zip(
                        repository.findPage(Integer.MAX_VALUE, 0, "name", "asc").map(entity -> entity.getId()).collectList(),
                        repository.findPage(2, 1, "name", "asc").map(entity -> entity.getId()).collectList())
                .doOnNext(result -> assertThat(result.getT2())
                        .isEqualTo(result.getT1().subList(1, 3)))
                .then();
    }

    private Mono<Long> countCapacities(String name) {
        return database.sql("SELECT COUNT(*) AS total FROM capacidades WHERE name = :name")
                .bind("name", name).map((row, metadata) -> row.get("total", Long.class)).one();
    }

    private Mono<Long> countOrphanAssociations() {
        return database.sql("SELECT COUNT(*) AS total FROM capacidad_tecnologias t "
                        + "LEFT JOIN capacidades c ON c.id = t.capacity_id WHERE c.id IS NULL")
                .map((row, metadata) -> row.get("total", Long.class)).one();
    }
}
