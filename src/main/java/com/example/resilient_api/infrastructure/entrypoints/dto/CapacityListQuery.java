package com.example.resilient_api.infrastructure.entrypoints.dto;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import com.example.resilient_api.domain.model.CapacitySort;
import com.example.resilient_api.domain.model.SortDirection;
import com.example.resilient_api.infrastructure.entrypoints.config.CapacityListConstants;
import org.springframework.web.reactive.function.server.ServerRequest;

public record CapacityListQuery(int page, int size, CapacitySort sortBy, SortDirection direction) {
    public static CapacityListQuery from(ServerRequest request) {
        int page = parseInteger(request, CapacityListConstants.PAGE_PARAM,
                CapacityListConstants.DEFAULT_PAGE);
        int size = parseInteger(request, CapacityListConstants.SIZE_PARAM,
                CapacityListConstants.DEFAULT_SIZE);
        if (page < 0 || size < 1 || size > CapacityListConstants.MAX_SIZE) {
            throw new BusinessException(TechnicalMessage.INVALID_PARAMETERS);
        }

        String rawSort = request.queryParam(CapacityListConstants.SORT_BY_PARAM)
                .or(() -> request.queryParam(CapacityListConstants.LEGACY_SORT_PARAM))
                .orElse(CapacitySort.NAME.value());
        CapacitySort sortBy = switch (rawSort.toLowerCase()) {
            case "name" -> CapacitySort.NAME;
            case "technologycount", "technologies" -> CapacitySort.TECHNOLOGY_COUNT;
            default -> throw new BusinessException(TechnicalMessage.INVALID_PARAMETERS);
        };

        String rawDirection = request.queryParam(CapacityListConstants.DIRECTION_PARAM)
                .orElse(SortDirection.ASC.value());
        SortDirection direction = switch (rawDirection.toLowerCase()) {
            case "asc" -> SortDirection.ASC;
            case "desc" -> SortDirection.DESC;
            default -> throw new BusinessException(TechnicalMessage.INVALID_PARAMETERS);
        };
        return new CapacityListQuery(page, size, sortBy, direction);
    }

    private static int parseInteger(ServerRequest request, String parameter, int defaultValue) {
        try {
            return Integer.parseInt(request.queryParam(parameter).orElse(String.valueOf(defaultValue)));
        } catch (NumberFormatException error) {
            throw new BusinessException(TechnicalMessage.INVALID_PARAMETERS);
        }
    }
}
