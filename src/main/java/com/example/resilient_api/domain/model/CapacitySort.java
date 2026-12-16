package com.example.resilient_api.domain.model;

public enum CapacitySort {
    NAME("name"),
    TECHNOLOGY_COUNT("technologyCount");

    private final String value;

    CapacitySort(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }
}
