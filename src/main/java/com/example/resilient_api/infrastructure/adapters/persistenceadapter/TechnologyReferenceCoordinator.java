package com.example.resilient_api.infrastructure.adapters.persistenceadapter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityDeletionOperation;
import com.example.resilient_api.domain.model.CapacityDeletionResult;
import com.example.resilient_api.domain.model.CapacityDeletionStatus;
import com.example.resilient_api.domain.spi.TechnologyGateway;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.reactive.TransactionalOperator;
import io.r2dbc.spi.R2dbcException;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Component
public class TechnologyReferenceCoordinator {
    private static final Logger LOGGER = LoggerFactory.getLogger(TechnologyReferenceCoordinator.class);
    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final TechnologyGateway technologies;

    public TechnologyReferenceCoordinator(DatabaseClient database, ReactiveTransactionManager transactionManager,
                                          TechnologyGateway technologies) {
        this.database = database;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.technologies = technologies;
    }

    public Mono<Capacity> save(Capacity capacity, Supplier<Mono<Capacity>> save) {
        return Mono.defer(() -> {
            UUID id = UUID.randomUUID();
            List<Long> ids = capacity.technologyIds().stream().distinct().sorted().toList();
            String payload = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
            return database.sql("""
                            INSERT INTO technology_reference_jobs (id, technology_ids, state)
                            VALUES (:id, :ids, 'RESERVING')
                            """)
                    .bind("id", id.toString()).bind("ids", payload).fetch().rowsUpdated()
                    .then(Mono.defer(() -> technologies.reserve(id, ids))
                            .then(saveReserved(id, save))
                            .onErrorResume(error -> database.sql("""
                                            UPDATE technology_reference_jobs SET state = 'RELEASE_PENDING'
                                            WHERE id = :id AND state = 'RESERVING'
                                            """)
                                    .bind("id", id.toString()).fetch().rowsUpdated()
                                    .then(Mono.error(error))));
        });
    }

    private Mono<Capacity> saveReserved(UUID id, Supplier<Mono<Capacity>> save) {
        return database.sql("SELECT state FROM technology_reference_jobs WHERE id = :id FOR UPDATE")
                .bind("id", id.toString()).map((row, metadata) -> row.get("state", String.class)).one()
                .filter("RESERVING"::equals)
                .switchIfEmpty(Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)))
                .then(Mono.defer(save))
                .flatMap(capacity -> database.sql("""
                                UPDATE technology_reference_jobs SET state = 'ACTIVE', capacity_id = :capacity
                                WHERE id = :id
                                """)
                        .bind("capacity", capacity.id()).bind("id", id.toString()).fetch().rowsUpdated()
                        .thenReturn(capacity))
                .as(transactions::transactional);
    }

    public Mono<Void> deleteWithReferences(Long capacityId) {
        return queueCapacityDeletion(capacityId)
                .switchIfEmpty(Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)))
                .then()
                .as(transactions::transactional)
                .onErrorMap(TechnologyReferenceCoordinator::isLocalFailure,
                        error -> new BusinessException(error, TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED));
    }

    public Mono<CapacityDeletionOperation> deleteCapacities(UUID operationId, List<Long> ids) {
        String encodedIds = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        return beginDeletion(operationId, ids, encodedIds)
                .onErrorResume(DuplicateKeyException.class, error -> loadOperation(operationId)
                        .flatMap(existing -> validateOperation(existing, encodedIds)))
                .onErrorMap(TechnologyReferenceCoordinator::isLocalFailure,
                        error -> new BusinessException(error, TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED))
                .flatMap(this::advanceDeletion)
                .onErrorMap(TechnologyReferenceCoordinator::isLocalFailure,
                        error -> new BusinessException(error, TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED));
    }

    private Mono<Operation> beginDeletion(UUID operationId, List<Long> ids, String encodedIds) {
        return loadOperation(operationId)
                .flatMap(existing -> validateOperation(existing, encodedIds))
                .switchIfEmpty(Mono.defer(() -> createDeletion(operationId, ids, encodedIds)))
                .as(transactions::transactional);
    }

    private Mono<Operation> validateOperation(Operation operation, String encodedIds) {
        return operation.capacityIds().equals(encodedIds)
                ? Mono.just(operation)
                : Mono.error(new BusinessException(TechnicalMessage.IDEMPOTENCY_KEY_REUSED));
    }

    private Mono<Operation> createDeletion(UUID operationId, List<Long> ids, String encodedIds) {
        return database.sql("""
                        INSERT INTO capacity_deletion_operations (id, capacity_ids, state)
                        VALUES (:id, :ids, 'PENDING')
                        """)
                .bind("id", operationId.toString()).bind("ids", encodedIds).fetch().rowsUpdated()
                .thenMany(Flux.fromIterable(ids).concatMap(id -> queueCapacityDeletion(id)
                        .map(cleanupId -> new DeletionResultSeed("PENDIENTE", cleanupId))
                        .defaultIfEmpty(new DeletionResultSeed("INEXISTENTE", null))
                        .flatMap(result -> insertDeletionResult(operationId, id, result.status(), result.cleanupId()))))
                .then(markDeletionCompleteIfReady(operationId))
                .then(loadOperation(operationId));
    }

    private Mono<Void> insertDeletionResult(UUID operationId, Long capacityId, String status, String cleanupId) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO capacity_deletion_results (operation_id, capacity_id, status, cleanup_id)
                        VALUES (:operation, :capacity, :status, :cleanup)
                        """)
                .bind("operation", operationId.toString())
                .bind("capacity", capacityId)
                .bind("status", status);
        statement = cleanupId == null ? statement.bindNull("cleanup", String.class) : statement.bind("cleanup", cleanupId);
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<String> queueCapacityDeletion(Long capacityId) {
        return database.sql("SELECT id FROM capacidades WHERE id = :id FOR UPDATE")
                .bind("id", capacityId)
                .map((row, metadata) -> row.get("id", Long.class))
                .one()
                .flatMap(existing -> database.sql("""
                                SELECT state FROM technology_reference_jobs
                                WHERE capacity_id = :id FOR UPDATE
                                """)
                        .bind("id", existing)
                        .map((row, metadata) -> row.get("state", String.class))
                        .one()
                        .switchIfEmpty(Mono.error(
                                new BusinessException(TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE)))
                        .flatMap(state -> {
                            if (!List.of("ACTIVE", "BOOTSTRAP").contains(state)) {
                                return Mono.error(new BusinessException(
                                        TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE));
                            }
                            return database.sql("DELETE FROM capacidades WHERE id = :id")
                                    .bind("id", existing).fetch().rowsUpdated()
                                    .filter(count -> count == 1L)
                                    .switchIfEmpty(Mono.error(new BusinessException(
                                            TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED)))
                                    .then(database.sql("""
                                                    UPDATE technology_reference_jobs
                                                    SET state = 'RELEASE_PENDING',
                                                        cleanup_id = COALESCE(cleanup_id, UUID())
                                                    WHERE capacity_id = :id AND state IN ('ACTIVE', 'BOOTSTRAP')
                                                    """)
                                            .bind("id", existing).fetch().rowsUpdated())
                                    .filter(count -> count == 1L)
                                    .switchIfEmpty(Mono.error(new BusinessException(
                                            TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED)))
                                    .then(database.sql("""
                                                    SELECT cleanup_id FROM technology_reference_jobs
                                                    WHERE capacity_id = :id
                                                    """)
                                            .bind("id", existing)
                                            .map((row, metadata) -> row.get("cleanup_id", String.class))
                                            .one());
                        }));
    }

    private Mono<CapacityDeletionOperation> advanceDeletion(Operation operation) {
        if ("REVIEW".equals(operation.state())) {
            return Mono.error(new BusinessException(TechnicalMessage.TECHNOLOGY_REFERENCE_CONFLICT));
        }
        if ("COMPLETED".equals(operation.state())) {
            return loadDeletionResponse(operation.id());
        }
        return loadPendingDeletionJobs(operation.id())
                .concatMap(job -> advanceDeletionJob(operation.id(), job)
                        .onErrorResume(BusinessException.class, error -> {
                            if (error.getTechnicalMessage() == TechnicalMessage.TECHNOLOGY_REFERENCE_CONFLICT) {
                                return markOperationForReview(operation.id()).then(Mono.error(error));
                            }
                            return error.getTechnicalMessage() == TechnicalMessage.TECHNOLOGY_SERVICE_UNAVAILABLE
                                    ? Mono.empty() : Mono.error(error);
                        }))
                .then(markDeletionCompleteIfReady(operation.id()))
                .then(loadDeletionResponse(operation.id()));
    }

    private Flux<DeletionJob> loadPendingDeletionJobs(UUID operationId) {
        return database.sql("""
                        SELECT j.id, j.technology_ids, j.state, r.cleanup_id, r.capacity_id
                        FROM capacity_deletion_results r
                        JOIN technology_reference_jobs j ON j.capacity_id = r.capacity_id
                        WHERE r.operation_id = :operation AND r.status = 'PENDIENTE'
                        ORDER BY r.capacity_id
                        """)
                .bind("operation", operationId.toString())
                .map((row, metadata) -> new DeletionJob(
                        UUID.fromString(row.get("id", String.class)),
                        Arrays.stream(row.get("technology_ids", String.class).split(","))
                                .map(Long::valueOf).toList(),
                        row.get("state", String.class),
                        row.get("cleanup_id", String.class),
                        row.get("capacity_id", Long.class)))
                .all();
    }

    private Mono<Void> advanceDeletionJob(UUID operationId, DeletionJob job) {
        if ("RELEASED".equals(job.state())) {
            return markCapacityDeletionComplete(operationId, job);
        }
        if ("RELEASE_PENDING".equals(job.state())) {
            return technologies.release(job.id(), job.technologyIds())
                    .then(database.sql("""
                                    UPDATE technology_reference_jobs SET state = 'DELETE_PENDING'
                                    WHERE id = :id AND state = 'RELEASE_PENDING'
                                    """)
                            .bind("id", job.id().toString()).fetch().rowsUpdated())
                    .then(deleteUnreferenced(operationId, job));
        }
        if ("DELETE_PENDING".equals(job.state())) {
            return deleteUnreferenced(operationId, job);
        }
        return Mono.error(new BusinessException(TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED));
    }

    private Mono<Void> deleteUnreferenced(UUID operationId, DeletionJob job) {
        return technologies.deleteUnreferenced(UUID.fromString(job.cleanupId()), job.technologyIds())
                .flatMap(completed -> completed
                        ? markCapacityDeletionComplete(operationId, job)
                        : Mono.empty());
    }

    private Mono<Void> markCapacityDeletionComplete(UUID operationId, DeletionJob job) {
        return database.sql("""
                        UPDATE technology_reference_jobs SET state = 'RELEASED'
                        WHERE id = :id AND state = 'DELETE_PENDING'
                        """)
                .bind("id", job.id().toString()).fetch().rowsUpdated()
                .then(database.sql("""
                                UPDATE capacity_deletion_results SET status = 'ELIMINADA'
                                WHERE operation_id = :operation AND capacity_id = :capacity
                                  AND status = 'PENDIENTE'
                                """)
                        .bind("operation", operationId.toString())
                        .bind("capacity", job.capacityId()).fetch().rowsUpdated())
                .then()
                .as(transactions::transactional)
                .onErrorMap(TechnologyReferenceCoordinator::isLocalFailure,
                        error -> new BusinessException(error, TechnicalMessage.CAPACITY_DELETION_UNCONFIRMED));
    }

    private Mono<Void> markOperationForReview(UUID operationId) {
        return database.sql("""
                        UPDATE capacity_deletion_operations SET state = 'REVIEW'
                        WHERE id = :id AND state = 'PENDING'
                        """)
                .bind("id", operationId.toString()).fetch().rowsUpdated().then();
    }

    private Mono<Void> markDeletionCompleteIfReady(UUID operationId) {
        return database.sql("""
                        UPDATE capacity_deletion_operations SET state = 'COMPLETED'
                        WHERE id = :id AND state = 'PENDING'
                          AND NOT EXISTS (
                              SELECT 1 FROM capacity_deletion_results
                              WHERE operation_id = :id AND status = 'PENDIENTE'
                          )
                        """)
                .bind("id", operationId.toString()).fetch().rowsUpdated().then();
    }

    private Mono<Operation> loadOperation(UUID operationId) {
        return database.sql("""
                        SELECT id, capacity_ids, state FROM capacity_deletion_operations WHERE id = :id
                        """)
                .bind("id", operationId.toString())
                .map((row, metadata) -> new Operation(
                        UUID.fromString(row.get("id", String.class)),
                        row.get("capacity_ids", String.class),
                        row.get("state", String.class)))
                .one();
    }

    private Mono<CapacityDeletionOperation> loadDeletionResponse(UUID operationId) {
        return Mono.zip(loadOperation(operationId), database.sql("""
                                SELECT capacity_id, status FROM capacity_deletion_results
                                WHERE operation_id = :id ORDER BY capacity_id
                                """)
                        .bind("id", operationId.toString())
                        .map((row, metadata) -> new CapacityDeletionResult(
                                row.get("capacity_id", Long.class),
                                CapacityDeletionStatus.valueOf(row.get("status", String.class))))
                        .all().collectList())
                .map(result -> new CapacityDeletionOperation(result.getT1().id(),
                        "PENDING".equals(result.getT1().state()), result.getT2()));
    }

    private static boolean isLocalFailure(Throwable error) {
        return error instanceof DataAccessException || error instanceof TransactionException
                || error instanceof R2dbcException;
    }

    @Scheduled(fixedDelayString = "${technology-service.references.poll-interval:10000}")
    public Mono<Void> reconcile() {
        return Mono.defer(() -> database.sql("""
                        UPDATE technology_reference_jobs SET state = 'RELEASE_PENDING'
                        WHERE state = 'RESERVING' AND created_at < CURRENT_TIMESTAMP - INTERVAL 5 MINUTE
                        """).fetch().rowsUpdated()
                .thenMany(database.sql("""
                                SELECT id, technology_ids, state, cleanup_id FROM technology_reference_jobs j
                                WHERE state IN ('BOOTSTRAP', 'RELEASE_PENDING', 'DELETE_PENDING')
                                  AND (cleanup_id IS NULL OR NOT EXISTS (
                                      SELECT 1 FROM capacity_deletion_results r
                                      WHERE r.cleanup_id = j.cleanup_id AND r.status = 'PENDIENTE'
                                  ))
                                ORDER BY last_attempt_at, created_at, id LIMIT 100
                                """)
                        .map((row, metadata) -> new Job(UUID.fromString(row.get("id", String.class)),
                                Arrays.stream(row.get("technology_ids", String.class).split(","))
                                        .map(Long::valueOf).toList(), row.get("state", String.class),
                                row.get("cleanup_id", String.class)))
                        .all())
                .concatMap(job -> database.sql("""
                                UPDATE technology_reference_jobs SET last_attempt_at = CURRENT_TIMESTAMP
                                WHERE id = :id
                                """)
                        .bind("id", job.id().toString()).fetch().rowsUpdated()
                        .then(Mono.defer(() -> reconcileJob(job))).onErrorResume(BusinessException.class, error -> {
                    LOGGER.warn("Technology reference job {} remains pending: {}", job.id(),
                            error.getTechnicalMessage().getCode());
                    return Mono.empty();
                })).then());
    }

    private Mono<Void> reconcileJob(Job job) {
        if ("DELETE_PENDING".equals(job.state())) {
            return technologies.deleteUnreferenced(UUID.fromString(job.cleanupId()), job.ids())
                    .flatMap(completed -> completed ? database.sql("""
                                    UPDATE technology_reference_jobs SET state = 'RELEASED'
                                    WHERE id = :id AND state = 'DELETE_PENDING'
                                    """)
                            .bind("id", job.id().toString()).fetch().rowsUpdated().then() : Mono.empty());
        }
        if ("BOOTSTRAP".equals(job.state())) {
            return technologies.reserve(job.id(), job.ids())
                    .then(database.sql("""
                                    UPDATE technology_reference_jobs SET state = 'ACTIVE'
                                    WHERE id = :id AND state = 'BOOTSTRAP'
                                    """)
                            .bind("id", job.id().toString()).fetch().rowsUpdated()).then();
        }
        return technologies.release(job.id(), job.ids())
                .then(database.sql("""
                                UPDATE technology_reference_jobs
                                SET state = CASE WHEN cleanup_id IS NULL THEN 'RELEASED' ELSE 'DELETE_PENDING' END
                                WHERE id = :id AND state = 'RELEASE_PENDING'
                                """)
                        .bind("id", job.id().toString()).fetch().rowsUpdated()).then();
    }

    private record Job(UUID id, List<Long> ids, String state, String cleanupId) { }

    private record Operation(UUID id, String capacityIds, String state) { }

    private record DeletionJob(UUID id, List<Long> technologyIds, String state, String cleanupId, Long capacityId) { }

    private record DeletionResultSeed(String status, String cleanupId) { }
}
