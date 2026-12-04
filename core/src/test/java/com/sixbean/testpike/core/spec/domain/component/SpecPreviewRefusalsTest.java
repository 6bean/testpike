package com.sixbean.testpike.core.spec.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the interface-list import preview refusals: each refusal carries its stable
 * dictionary key and the offending values as positional parameters, and the
 * English fallback still names them plus a literal repair entry.
 */
class SpecPreviewRefusalsTest {

    @Test
    void previewNotFoundCarriesId() {
        assertKey(SpecPreviewRefusals.previewNotFound(42L), "spec.preview.not_found", "42");
        ServiceException refusal = SpecPreviewRefusals.previewNotFound(42L);
        assertTrue(refusal.getMessage().contains("interface list page"),
                "fallback sentence must name interface list page: " + refusal.getMessage());
    }

    @Test
    void extractionPendingCarriesItsKey() {
        ServiceException refusal = SpecPreviewRefusals.extractionPending();
        assertEquals("spec.preview.extraction_pending", refusal.getMessageKey());
        assertEquals(0, refusal.getParams() == null ? 0 : refusal.getParams().length);
        assertTrue(refusal.getMessage().contains("interface list page"),
                "fallback sentence must name interface list page: " + refusal.getMessage());
    }

    @Test
    void keyNotInPreviewCarriesKeyValue() {
        assertKey(SpecPreviewRefusals.keyNotInPreview("GET /nope"), "spec.preview.key_not_in_list", "GET /nope");
        ServiceException refusal = SpecPreviewRefusals.keyNotInPreview("GET /nope");
        assertTrue(refusal.getMessage().contains("GET /nope"),
                "fallback sentence must name GET /nope: " + refusal.getMessage());
    }

    @Test
    void skeletonParseFailedCarriesItsKey() {
        ServiceException refusal = SpecPreviewRefusals.skeletonParseFailed();
        assertEquals("spec.preview.skeleton_parse_failed", refusal.getMessageKey());
        assertEquals(0, refusal.getParams() == null ? 0 : refusal.getParams().length);
        assertTrue(refusal.getMessage().contains("parameter skeleton"),
                "fallback sentence must name parameter skeleton: " + refusal.getMessage());
    }
}
