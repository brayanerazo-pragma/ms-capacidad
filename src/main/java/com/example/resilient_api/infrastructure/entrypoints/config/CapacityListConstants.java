package com.example.resilient_api.infrastructure.entrypoints.config;

public final class CapacityListConstants {
    public static final String CAPACITY_PATH = "/capacidades";
    public static final String CAPACITY_BY_IDS_PATH = CAPACITY_PATH + "/por-ids";
    public static final String CAPACITY_DELETION_PATH = CAPACITY_PATH + "/eliminaciones";
    public static final String PAGE_PARAM = "page";
    public static final String SIZE_PARAM = "size";
    public static final String SORT_BY_PARAM = "sortBy";
    public static final String LEGACY_SORT_PARAM = "sort";
    public static final String DIRECTION_PARAM = "direction";
    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 10;
    public static final int MAX_SIZE = 100;

    private CapacityListConstants() {
    }
}
