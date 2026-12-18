package com.example.resilient_api.infrastructure.adapters.persistenceadapter.repository;

import com.example.resilient_api.infrastructure.adapters.persistenceadapter.entity.CapacityEntity;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public interface CapacityRepository extends ReactiveCrudRepository<CapacityEntity, Long> {
    Mono<CapacityEntity> findByName(String name);

    @Modifying
    @Query("INSERT INTO capacidad_tecnologias (capacity_id, technology_id) VALUES (:capacityId, :technologyId)")
    Mono<Integer> insertTechnology(@Param("capacityId") Long capacityId, @Param("technologyId") Long technologyId);

    @Query("SELECT t.technology_id FROM capacidad_tecnologias t WHERE t.capacity_id = :capacityId")
    Flux<Long> findTechnologyIds(@Param("capacityId") Long capacityId);

    @Query("SELECT COUNT(*) FROM capacidades")
    Mono<Long> countAll();

    @Query("""
            SELECT c.id, c.name, c.description
            FROM capacidades c
            LEFT JOIN capacidad_tecnologias ct ON ct.capacity_id = c.id
            GROUP BY c.id, c.name, c.description
            ORDER BY
                CASE WHEN :sortBy = 'name' AND :direction = 'asc' THEN c.name END ASC,
                CASE WHEN :sortBy = 'name' AND :direction = 'desc' THEN c.name END DESC,
                CASE WHEN :sortBy = 'technologyCount' AND :direction = 'asc' THEN COUNT(ct.technology_id) END ASC,
                CASE WHEN :sortBy = 'technologyCount' AND :direction = 'desc' THEN COUNT(ct.technology_id) END DESC,
                c.id ASC
            LIMIT :size OFFSET :offset
            """)
    Flux<CapacityEntity> findPage(@Param("size") int size, @Param("offset") int offset,
                                  @Param("sortBy") String sortBy, @Param("direction") String direction);
}
