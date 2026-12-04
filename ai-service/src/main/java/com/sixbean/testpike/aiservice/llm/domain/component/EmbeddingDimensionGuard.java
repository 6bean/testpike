package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.llm.domain.LlmEmbeddingResult;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.List;


@Component
public class EmbeddingDimensionGuard {

    
    public void check(LlmEmbeddingResult result, Integer expectedDimension) {
        if (expectedDimension == null || result == null || result.embeddings().isEmpty()) {
            return;
        }
        List<float[]> vectors = result.embeddings();
        for (int i = 0; i < vectors.size(); i++) {
            int actual = vectors.get(i) == null ? 0 : vectors.get(i).length;
            if (actual != expectedDimension) {
                throw new ServiceException(
                        "The embedding provider returned vector dimension " + actual
                                + " but the configured dimension is " + expectedDimension
                                + " (model=" + result.model() + ", entry " + (i + 1) + ")."
                                + " Vector dimensions are bound to the vector table: switching the"
                                + " embedding model requires rebuilding the vector table and"
                                + " re-ingesting the documents; first check the vector dimension"
                                + " setting in System settings - Model catalogue.",
                        BizErrorCode.VALIDATION_ERROR);
            }
        }
    }
}
