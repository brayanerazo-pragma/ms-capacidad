package com.example.resilient_api.infrastructure.adapters.persistenceadapter.mapper;

import com.example.resilient_api.application.config.MapStructConfig;
import com.example.resilient_api.domain.model.Capacity;
import com.example.resilient_api.infrastructure.adapters.persistenceadapter.entity.CapacityEntity;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(config = MapStructConfig.class)
public interface CapacityEntityMapper {
    @Mapping(target = "id", ignore = true)
    CapacityEntity toEntity(Capacity capacity);
}
