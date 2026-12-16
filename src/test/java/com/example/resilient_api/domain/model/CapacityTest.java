package com.example.resilient_api.domain.model;

import com.example.resilient_api.domain.enums.TechnicalMessage;
import com.example.resilient_api.domain.exceptions.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;

class CapacityTest {
    private static final List<Long> IDS = List.of(1L, 2L, 3L);

    @Test
    void normalizesAndDefensivelyCopiesIds() {
        List<Long> ids = new ArrayList<>(IDS);
        Capacity capacity = new Capacity(12L, "  Backend  ", "  Desarrollo  ", ids);
        List<Long> technologyIds = capacity.technologyIds();
        ids.clear();
        assertEquals("Backend", capacity.name());
        assertEquals("Desarrollo", capacity.description());
        assertEquals(IDS, technologyIds);
        assertThrows(UnsupportedOperationException.class, () -> technologyIds.add(4L));
        assertEquals(new Capacity(null, "Backend", "Desarrollo", IDS), capacity.forRegistration());
    }

    @Test
    void enforcesTextBoundsInUnicodeCodePoints() {
        Capacity max = new Capacity(null, "😀".repeat(50), "a".repeat(90), IDS);
        assertEquals(50, max.name().codePointCount(0, max.name().length()));
        for (String invalid : Arrays.asList(null, "", "   ", "a".repeat(51))) {
            assertError(TechnicalMessage.INVALID_CAPACITY_NAME,
                    () -> new Capacity(null, invalid, "Descripcion", IDS));
        }
        for (String invalid : Arrays.asList(null, "", "   ", "a".repeat(91))) {
            assertError(TechnicalMessage.INVALID_CAPACITY_DESCRIPTION,
                    () -> new Capacity(null, "Backend", invalid, IDS));
        }
    }

    @Test
    void enforcesTechnologyCountAndIdentifiers() {
        new Capacity(null, "Backend", "Descripcion", LongStream.rangeClosed(1, 20).boxed().toList());
        for (List<Long> ids : Arrays.asList(null, List.of(1L, 2L),
                LongStream.rangeClosed(1, 21).boxed().toList())) {
            assertError(TechnicalMessage.INVALID_TECHNOLOGY_COUNT,
                    () -> new Capacity(null, "Backend", "Descripcion", ids));
        }
        for (List<Long> ids : List.of(List.of(1L, 1L, 3L), List.of(0L, 2L, 3L),
                List.of(-1L, 2L, 3L), Arrays.<Long>asList(null, 2L, 3L))) {
            assertError(TechnicalMessage.DUPLICATE_OR_INVALID_TECHNOLOGY,
                    () -> new Capacity(null, "Backend", "Descripcion", ids));
        }
    }

    private void assertError(TechnicalMessage expected, Runnable action) {
        assertEquals(expected, assertThrows(BusinessException.class, action::run).getTechnicalMessage());
    }
}
