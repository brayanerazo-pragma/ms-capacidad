package com.example.resilient_api.domain.model;

import java.util.List;

public record CapacityPage(List<Capacity> content, long totalElements) {
    public CapacityPage {
        content = content == null ? List.of() : List.copyOf(content);
    }
}
