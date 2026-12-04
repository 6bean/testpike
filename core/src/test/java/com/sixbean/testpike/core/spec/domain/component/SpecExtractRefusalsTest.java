package com.sixbean.testpike.core.spec.domain.component;

import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;

/**
 * Key-anchor contract for the interface-list extraction refusals: each document
 * state, the over-count rejection and the unreachable message service carry a
 * stable dictionary key, and the over-count refusal names both numbers.
 */
class SpecExtractRefusalsTest {

    @Test
    void documentNotReadyCarriesTheStateKey() {
        assertKey(SpecExtractRefusals.documentNotReady(0), "spec.extract.doc_parsing");
        assertKey(SpecExtractRefusals.documentNotReady(3), "spec.extract.doc_extracting");
        assertKey(SpecExtractRefusals.documentNotReady(2), "spec.extract.doc_not_parsed");
    }

    @Test
    void tooManyChunksCarriesBothNumbers() {
        assertKey(SpecExtractRefusals.tooManyChunks(12, 5), "spec.extract.too_many_chunks", "12", "5");
    }

    @Test
    void publishFailedCarriesTheKey() {
        assertKey(SpecExtractRefusals.publishFailed(new IllegalStateException("broker down")),
                "spec.extract.publish_failed");
    }
}
