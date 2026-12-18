package com.example.resilient_api.domain.model;

import java.util.List;

public record CapacityDetails(Long id, String name, String description, List<Technology> technologies) {
    public CapacityDetails {
        technologies = technologies == null ? List.of() : List.copyOf(technologies);
    }
}
