package com.example.resilient_api.infrastructure.adapters.persistenceadapter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.model.CapacityDeletionOperation;
import com.example.resilient_api.domain.model.CapacityPage;
import com.example.resilient_api.domain.model.CapacitySort;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.entity.CapacityEntity;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.mapper.CapacityEntityMapper;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.repository.CapacityRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Repository
public class CapacityPersistenceAdapter implements CapacityPersistencePort {
    private final CapacityRepository capacityRepository;
    private final TransactionalOperator transactions;
    private final CapacityEntityMapper mapper;
    private final TechnologyReferenceCoordinator references;

    public CapacityPersistenceAdapter(CapacityRepository capacityRepository,
                                      ReactiveTransactionManager transactionManager,
                                      CapacityEntityMapper mapper,
                                      TechnologyReferenceCoordinator references) {
        this.capacityRepository = capacityRepository;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.mapper = mapper;
        this.references = references;
    }

    @Override
    public Mono<Boolean> existsByName(String name) {
        return capacityRepository.findByName(name)
                .hasElement();
    }

    @Override
    public Mono<Capacity> save(Capacity capacity) {
        return references.save(capacity, () -> saveLocally(capacity));
    }

    private Mono<Capacity> saveLocally(Capacity capacity) {
        return capacityRepository.save(mapper.toEntity(capacity))
                .onErrorMap(DuplicateKeyException.class,
                        error -> new BusinessException(TechnicalMessage.CAPACITY_ALREADY_EXISTS))
                .flatMap(saved -> Flux.fromIterable(capacity.technologyIds())
                        .concatMap(id -> capacityRepository.insertTechnology(saved.getId(), id))
                        .then(
                                Mono.just(
                                        new Capacity(saved.getId(), saved.getName(),
                                                saved.getDescription(), capacity.technologyIds())
                                )
                        ))
                .as(transactions::transactional);
    }

    @Override
    public Mono<CapacityPage> findPage(int page, int size, CapacitySort sortBy, SortDirection direction) {
        int offset = page * size;
        Flux<CapacityEntity> capacities = capacityRepository.findPage(size, offset, sortBy.value(), direction.value());

        Mono<List<Capacity>> content = capacities
                .flatMapSequential(entity -> capacityRepository.findTechnologyIds(entity.getId())
                        .collectList()
                        .map(ids -> new Capacity(entity.getId(), entity.getName(),
                                entity.getDescription(), ids)))
                .collectList();

        return Mono.zip(capacityRepository.countAll(), content)
                .map(result -> new CapacityPage(result.getT2(), result.getT1()));
    }

    @Override
    public Flux<Capacity> findByIds(List<Long> ids) {
        return capacityRepository.findAllById(ids)
                .flatMap(entity -> capacityRepository.findTechnologyIds(entity.getId())
                        .collectList()
                        .map(technologyIds -> new Capacity(entity.getId(), entity.getName(),
                                entity.getDescription(), technologyIds)));
    }

    @Override
    public Mono<CapacityDeletionOperation> deleteCapacities(UUID operationId, List<Long> ids) {
        return references.deleteCapacities(operationId, ids);
    }
}
