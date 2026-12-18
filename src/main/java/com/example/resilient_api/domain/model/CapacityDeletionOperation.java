package com.example.resilient_api.domain.model;

import java.util.List;
import java.util.UUID;

public record CapacityDeletionOperation(UUID operationId, boolean pending, List<CapacityDeletionResult> results) {
    public CapacityDeletionOperation {
        results = List.copyOf(results);
    }
}
