package com.example.resilient_api.domain.model;

import java.util.List;

public record CapacityDetailsPage(List<CapacityDetails> content, long totalElements) {
    public CapacityDetailsPage {
        content = content == null ? List.of() : List.copyOf(content);
    }
}
