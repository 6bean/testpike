package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.llm.domain.LlmEmbeddingResult;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class EmbeddingDimensionGuardTest {

    private static LlmEmbeddingResult result(int... dims) {
        List<float[]> vectors = new java.util.ArrayList<>();
        for (int d : dims) {
            vectors.add(new float[d]);
        }
        return new LlmEmbeddingResult(vectors, "bailian", "text-embedding-v3", 0, 0);
    }

    @Test
    void matchingDimensionsPass() {
        assertDoesNotThrow(() -> new EmbeddingDimensionGuard().check(result(4, 4), 4));
    }

    @Test
    void mismatchedDimensionRefusesNamingExpectedAndActual() {
        ServiceException e = assertThrows(ServiceException.class,
                () -> new EmbeddingDimensionGuard().check(result(4, 3), 4));
        assertTrue(e.getMessage().contains("4"), "must name the expected dimension: " + e.getMessage());
        assertTrue(e.getMessage().contains("3"), "must name the actual dimension: " + e.getMessage());
        assertTrue(e.getMessage().contains("rebuild"),
                "must tell the operator to rebuild the vector table after a model switch: "
                        + e.getMessage());
        assertEquals(BizErrorCode.VALIDATION_ERROR, e.getCode());
    }

    @Test
    void nullExpectedDimensionSkipsCheckForLegacyCatalogue() {
        assertDoesNotThrow(() -> new EmbeddingDimensionGuard().check(result(7), null));
    }

    @Test
    void emptyResultPassesCountIsJudgedByCaller() {
        LlmEmbeddingResult empty = new LlmEmbeddingResult(List.of(), "bailian", "m", 0, 0);
        assertDoesNotThrow(() -> new EmbeddingDimensionGuard().check(empty, 4));
    }
}
