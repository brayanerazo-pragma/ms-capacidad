package com.example.resilient_api.infrastructure.adapters.persistenceadapter;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.domain.spi.CapacityPersistencePort;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.mapper.CapacityEntityMapper;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.repository.CapacityRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class CapacityPersistenceAdapter implements CapacityPersistencePort {
    private final CapacityRepository capacityRepository;
    private final TransactionalOperator transactions;
    private final CapacityEntityMapper mapper;

    public CapacityPersistenceAdapter(CapacityRepository capacityRepository,
                                      ReactiveTransactionManager transactionManager,
                                      CapacityEntityMapper mapper) {
        this.capacityRepository = capacityRepository;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.mapper = mapper;
    }

    @Override
    public Mono<Boolean> existsByName(String name) {
        return capacityRepository.findByName(name)
                .hasElement();
    }

    @Override
    public Mono<Capacity> save(Capacity capacity) {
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
}
