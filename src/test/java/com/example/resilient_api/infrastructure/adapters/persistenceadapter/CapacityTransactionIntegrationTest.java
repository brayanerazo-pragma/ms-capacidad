package com.example.resilient_api.infrastructure.adapters.persistenceadapter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityDeletionResult;
import com.example.resilient_api.domain.model.CapacityDeletionStatus;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.repository.CapacityRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataAccessException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.connection.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import io.r2dbc.spi.ConnectionFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@EnabledIfEnvironmentVariable(named = "CAPACITY_MYSQL_INTEGRATION_TEST", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "technology-service.references.scheduling-enabled=false")
class CapacityTransactionIntegrationTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    CapacityPersistenceAdapter persistence;

    @Autowired
    DatabaseClient database;

    @Autowired
    CapacityRepository repository;

    @Autowired
    TechnologyReferenceCoordinator references;

    @Autowired
    ConnectionFactory connectionFactory;

    @MockBean
    TechnologyGateway technologies;

    @BeforeEach
    void acceptsReferenceReservations() {
        when(technologies.reserve(any(), anyList())).thenReturn(Mono.empty());
        when(technologies.release(any(), anyList())).thenReturn(Mono.empty());
        when(technologies.deleteUnreferenced(any(), anyList())).thenReturn(Mono.just(true));
    }

    @Test
    void backfillsExistingAssociationsAndRetriesTheSameReservationUntilConfirmed() {
        String name = "Legacy-" + UUID.randomUUID();
        ResourceDatabasePopulator migration = new ResourceDatabasePopulator(
                new ClassPathResource("technology-reference-jobs.sql"));
        StepVerifier.create(database.sql("INSERT INTO capacidades (name, description) VALUES (:name, 'Legacy')")
                .bind("name", name).fetch().rowsUpdated()
                .then(database.sql("SELECT id FROM capacidades WHERE name = :name").bind("name", name)
                        .map((row, metadata) -> row.get("id", Long.class)).one())
                .flatMap(capacityId -> database.sql("""
                                INSERT INTO capacidad_tecnologias (capacity_id, technology_id)
                                VALUES (:id, 1), (:id, 2), (:id, 3)
                                """)
                        .bind("id", capacityId).fetch().rowsUpdated()
                        .then(migration.populate(connectionFactory))
                        .then(database.sql("SELECT id FROM technology_reference_jobs WHERE capacity_id = :id")
                                .bind("id", capacityId).map((row, metadata) -> UUID.fromString(row.get("id", String.class)))
                                .one())
                        .flatMap(operationId -> {
                            when(technologies.reserve(org.mockito.ArgumentMatchers.eq(operationId), anyList()))
                                    .thenReturn(Mono.error(
                                            new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)));
                            return references.reconcile().then(jobState(operationId))
                                    .doOnNext(state -> assertThat(state).isEqualTo("BOOTSTRAP"))
                                    .then(Mono.defer(() -> {
                                        when(technologies.reserve(org.mockito.ArgumentMatchers.eq(operationId), anyList()))
                                                .thenReturn(Mono.empty());
                                        return references.reconcile();
                                    }))
                                    .then(jobState(operationId))
                                    .doOnNext(state -> {
                                        assertThat(state).isEqualTo("ACTIVE");
                                        verify(technologies, org.mockito.Mockito.times(2)).reserve(operationId,
                                                List.of(1L, 2L, 3L));
                                    });
                        })))
                .expectNext("ACTIVE").expectComplete().verify(TIMEOUT);
    }

    @Test
    void reservesBeforeSavingAndCommitsItsDurableReferenceWithTheCapacity() {
        String name = "Reserve-" + UUID.randomUUID();
        AtomicReference<UUID> operation = new AtomicReference<>();
        when(technologies.reserve(any(), anyList())).thenAnswer(call -> {
            operation.set(call.getArgument(0));
            return countCapacities(name).doOnNext(count -> assertThat(count).isZero()).then();
        });
        StepVerifier.create(persistence.save(new Capacity(null, name, "Test", List.of(1L, 2L, 3L)))
                        .flatMap(saved -> jobState(operation.get()).doOnNext(state -> assertThat(state).isEqualTo("ACTIVE"))
                                .thenReturn(saved.id())))
                .expectNextMatches(id -> id > 0).expectComplete().verify(TIMEOUT);
    }

    @Test
    void retainsFailedReservationsUntilAnIdempotentReleaseSucceedsWithoutRequestingDeletion() {
        String name = "Failed-" + UUID.randomUUID();
        AtomicReference<UUID> operation = new AtomicReference<>();
        when(technologies.reserve(any(), anyList())).thenAnswer(call -> {
            operation.set(call.getArgument(0));
            return Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE));
        });
        Mono<Void> scenario = persistence.save(new Capacity(null, name, "Test", List.of(1L, 2L, 3L)))
                .then(Mono.<Void>error(new AssertionError("Registration must fail")))
                .onErrorResume(BusinessException.class, error -> {
                    assertThat(error.getTechnicalMessage()).isEqualTo(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE);
                    return Mono.empty();
                })
                .then(Mono.defer(() -> jobState(operation.get())))
                .doOnNext(state -> assertThat(state).isEqualTo("RELEASE_PENDING"))
                .then(Mono.defer(() -> {
                    when(technologies.release(any(), anyList()))
                            .thenReturn(Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)));
                    return references.reconcile();
                }))
                .then(Mono.defer(() -> jobState(operation.get())))
                .doOnNext(state -> assertThat(state).isEqualTo("RELEASE_PENDING"))
                .then(Mono.defer(() -> {
                    when(technologies.release(any(), anyList())).thenReturn(Mono.empty());
                    return references.reconcile();
                }))
                .then(Mono.defer(() -> jobState(operation.get())))
                .doOnNext(state -> assertThat(state).isEqualTo("RELEASED"))
                .then(countCapacities(name)).doOnNext(count -> assertThat(count).isZero()).then();
        StepVerifier.create(scenario).expectComplete().verify(TIMEOUT);
        verify(technologies, org.mockito.Mockito.never()).deleteUnreferenced(
                org.mockito.ArgumentMatchers.eq(operation.get()), anyList());
    }

    @Test
    void recoveryFencesALateRegistrationBeforeReleasingItsReservation() {
        String name = "Late-" + UUID.randomUUID();
        Sinks.One<UUID> started = Sinks.one();
        Sinks.Empty<Void> reservation = Sinks.empty();
        when(technologies.reserve(any(), anyList())).thenAnswer(call -> {
            started.tryEmitValue(call.getArgument(0));
            return reservation.asMono();
        });
        Mono<Void> registration = persistence.save(new Capacity(null, name, "Test", List.of(1L, 2L, 3L)))
                .then(Mono.<Void>error(new AssertionError("Late registration must be fenced")))
                .onErrorResume(BusinessException.class, error -> {
                    assertThat(error.getTechnicalMessage()).isEqualTo(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE);
                    return Mono.empty();
                });
        Mono<Void> recovery = started.asMono().flatMap(id -> database.sql("""
                        UPDATE technology_reference_jobs SET created_at = CURRENT_TIMESTAMP - INTERVAL 10 MINUTE
                        WHERE id = :id
                        """).bind("id", id.toString()).fetch().rowsUpdated()
                .then(references.reconcile())
                .then(jobState(id)).doOnNext(state -> assertThat(state).isEqualTo("RELEASED"))
                .doOnNext(state -> reservation.tryEmitEmpty()).then());
        StepVerifier.create(Mono.when(registration, recovery).then(countCapacities(name)))
                .expectNext(0L).expectComplete().verify(TIMEOUT);
    }

    @Test
    void queuesReleaseAtomicallyAndKeepsCleanupPendingUntilTechnologyConfirmsCompletion() {
        when(technologies.deleteUnreferenced(any(), anyList())).thenReturn(Mono.just(false));
        StepVerifier.create(persistence.save(new Capacity(null, "Delete-" + UUID.randomUUID(),
                        "Test", List.of(1L, 2L, 3L)))
                .flatMap(saved -> references.deleteWithReferences(saved.id())
                        .then(stateForCapacity(saved.id()))
                        .doOnNext(state -> assertThat(state).isEqualTo("RELEASE_PENDING"))
                        .then(references.reconcile())
                        .then(stateForCapacity(saved.id()))
                        .doOnNext(state -> assertThat(state).isEqualTo("DELETE_PENDING"))
                        .then(references.reconcile())
                        .then(stateForCapacity(saved.id()))
                        .doOnNext(state -> assertThat(state).isEqualTo("DELETE_PENDING"))
                        .then(Mono.defer(() -> {
                            when(technologies.deleteUnreferenced(any(), anyList())).thenReturn(Mono.just(true));
                            return references.reconcile();
                        }))
                        .then(stateForCapacity(saved.id()))))
                .expectNext("RELEASED").expectComplete().verify(TIMEOUT);
    }

    @Test
    void rollsBackDeletionAndOutboxTogetherWhenTheLocalDeleteFails() {
        String trigger = "fail_delete_" + UUID.randomUUID().toString().replace("-", "");
        StepVerifier.create(persistence.save(new Capacity(null, "Keep-" + UUID.randomUUID(),
                        "Test", List.of(1L, 2L, 3L))).flatMap(saved ->
                Mono.usingWhen(database.sql("CREATE TRIGGER " + trigger
                                + " BEFORE DELETE ON capacidades FOR EACH ROW BEGIN IF OLD.id = " + saved.id()
                                + " THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced failure'; END IF; END")
                                .fetch().rowsUpdated(),
                        resource -> references.deleteWithReferences(saved.id())
                                .then(Mono.<Void>error(new AssertionError("Delete must fail")))
                                .onErrorResume(BusinessException.class, error -> {
                                    assertThat(error.getTechnicalMessage())
                                            .isEqualTo(TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED);
                                    return Mono.empty();
                                })
                                .then(stateForCapacity(saved.id()))
                                .doOnNext(state -> assertThat(state).isEqualTo("ACTIVE"))
                                .then(database.sql("SELECT id FROM capacidades WHERE id = :id")
                                        .bind("id", saved.id()).fetch().one().hasElement()),
                        resource -> database.sql("DROP TRIGGER " + trigger).fetch().rowsUpdated().then())))
                .expectNext(true).expectComplete().verify(TIMEOUT);
    }

    @Test
    void retriesTheSameDeletionOperationWithoutRepeatingReleaseOrChangingCleanupKey() {
        AtomicReference<UUID> cleanupOperation = new AtomicReference<>();
        AtomicReference<Integer> cleanupCalls = new AtomicReference<>(0);
        when(technologies.deleteUnreferenced(any(), anyList())).thenAnswer(call -> {
            UUID current = call.getArgument(0);
            UUID first = cleanupOperation.get();
            if (first == null) {
                cleanupOperation.set(current);
            } else {
                assertThat(current).isEqualTo(first);
            }
            int count = cleanupCalls.updateAndGet(value -> value + 1);
            if (count == 2) {
                return Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE));
            }
            return Mono.just(count > 2);
        });

        Mono<Void> scenario = persistence.save(new Capacity(null, "Idempotent-" + UUID.randomUUID(),
                        "Test", List.of(1L, 2L, 3L)))
                .flatMap(saved -> {
                    UUID operationId = UUID.randomUUID();
                    List<Long> ids = List.of(saved.id(), Long.MAX_VALUE);
                    return persistence.deleteCapacities(operationId, ids)
                            .doOnNext(result -> {
                                assertThat(result.pending()).isTrue();
                                assertThat(result.results()).extracting(CapacityDeletionResult::status)
                                        .containsExactly(CapacityDeletionStatus.PENDIENTE,
                                                CapacityDeletionStatus.INEXISTENTE);
                            })
                            .then(persistence.deleteCapacities(operationId, ids))
                            .doOnNext(result -> assertThat(result.pending()).isTrue())
                            .then(persistence.deleteCapacities(operationId, ids))
                            .doOnNext(result -> {
                                assertThat(result.operationId()).isEqualTo(operationId);
                                assertThat(result.pending()).isFalse();
                                assertThat(result.results()).extracting(CapacityDeletionResult::status)
                                        .containsExactly(CapacityDeletionStatus.ELIMINADA,
                                                CapacityDeletionStatus.INEXISTENTE);
                            })
                            .then(persistence.deleteCapacities(operationId, List.of(saved.id())))
                            .then(Mono.<Void>error(new AssertionError("Reused key must be rejected")))
                            .onErrorResume(BusinessException.class, error -> {
                                assertThat(error.getTechnicalMessage())
                                        .isEqualTo(TechnicalMessage.IDEMPOTENCY_KEY_REUSED);
                                return Mono.empty();
                            })
                            .then(countCapacities(saved.name()).doOnNext(count -> assertThat(count).isZero()).then())
                            .then();
                });

        StepVerifier.create(scenario).expectComplete().verify(TIMEOUT);
        verify(technologies, org.mockito.Mockito.times(1)).release(any(), anyList());
        verify(technologies, org.mockito.Mockito.times(3)).deleteUnreferenced(any(), anyList());
    }

    private Mono<String> jobState(UUID id) {
        return database.sql("SELECT state FROM technology_reference_jobs WHERE id = :id")
                .bind("id", id.toString()).map((row, metadata) -> row.get("state", String.class)).one();
    }

    private Mono<String> stateForCapacity(Long id) {
        return database.sql("SELECT state FROM technology_reference_jobs WHERE capacity_id = :id")
                .bind("id", id).map((row, metadata) -> row.get("state", String.class)).one();
    }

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
