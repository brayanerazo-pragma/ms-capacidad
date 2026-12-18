package com.example.resilient_api.domain.model;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;

import java.util.HashSet;
import java.util.List;

public record Capacity(Long id, String name, String description, List<Long> technologyIds) {
    public static final int MIN_TECHNOLOGIES = 3;
    public static final int MAX_TECHNOLOGIES = 20;
    public static final int MAX_NAME_LENGTH = 50;
    public static final int MAX_DESCRIPTION_LENGTH = 90;

    public Capacity {
        name = name == null ? null : name.trim();
        description = description == null ? null : description.trim();
        validateName(name);
        validateDescription(description);
        validateTechnologyIds(technologyIds);
        technologyIds = List.copyOf(technologyIds);
    }

    public Capacity forRegistration() {
        return new Capacity(null, name, description, technologyIds);
    }

    private static void validateName(String name) {
        if (name == null || name.isEmpty() || name.codePointCount(0, name.length()) > MAX_NAME_LENGTH) {
            throw new BusinessException(TechnicalMessage.INVALID_CAPACITY_NAME);
        }
    }

    private static void validateDescription(String description) {
        if (description == null || description.isEmpty()
                || description.codePointCount(0, description.length()) > MAX_DESCRIPTION_LENGTH) {
            throw new BusinessException(TechnicalMessage.INVALID_CAPACITY_DESCRIPTION);
        }
    }

    private static void validateTechnologyIds(List<Long> technologyIds) {
        if (technologyIds == null || technologyIds.size() < MIN_TECHNOLOGIES
                || technologyIds.size() > MAX_TECHNOLOGIES) {
            throw new BusinessException(TechnicalMessage.INVALID_TECHNOLOGY_COUNT);
        }
        if (technologyIds.stream().anyMatch(idValue -> idValue == null || idValue <= 0)
                || new HashSet<>(technologyIds).size() != technologyIds.size()) {
            throw new BusinessException(TechnicalMessage.DUPLICATE_OR_INVALID_TECHNOLOGY);
        }
    }
}
