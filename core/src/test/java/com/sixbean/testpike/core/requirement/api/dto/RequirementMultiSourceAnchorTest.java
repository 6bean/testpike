package com.sixbean.testpike.core.requirement.api.dto;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract tests for the multi-source anchor shape (P batch joint extraction:
 * one requirement point may draw its evidence from several documents of a
 * document set, so the anchor stores an anchors array
 * [{documentId, chunkIds, evidence}] next to the legacy single-source keys).
 * The read-side normalisation of the legacy shape is a single point
 * (effectiveSources) - no consumer may assemble the fallback itself.
 */
class RequirementMultiSourceAnchorTest {

    @Test
    void legacySingleSourceFormNormalisesToOneEffectiveSource() {
        RequirementSourceAnchor legacy =
                new RequirementSourceAnchor(88L, List.of(41L, 42L), "verbatim excerpt");
        List<RequirementAnchorSource> sources = legacy.effectiveSources();
        assertEquals(1, sources.size());
        assertEquals(88L, sources.get(0).documentId());
        assertEquals(List.of(41L, 42L), sources.get(0).chunkIds());
        assertEquals("verbatim excerpt", sources.get(0).evidence());
    }

    @Test
    void multiSourceFormIsReturnedExactlyAsWritten() {
        RequirementAnchorSource first =
                new RequirementAnchorSource(10L, List.of(1L, 2L), "excerpt from doc ten");
        RequirementAnchorSource second =
                new RequirementAnchorSource(11L, List.of(7L), "excerpt from doc eleven");
        RequirementSourceAnchor anchor = new RequirementSourceAnchor(
                null, List.of(), null, null, List.of(first, second));
        List<RequirementAnchorSource> sources = anchor.effectiveSources();
        assertEquals(2, sources.size());
        assertEquals(10L, sources.get(0).documentId());
        assertEquals(11L, sources.get(1).documentId());
        assertEquals(List.of(1L, 2L), sources.get(0).chunkIds());
    }

    @Test
    void pictureOnlyAnchorStillReportsNoFakeTextSource() {
        RequirementSourceAnchor pictureOnly =
                new RequirementSourceAnchor(null, List.of(), null, List.of(66L));
        assertTrue(pictureOnly.effectiveSources().isEmpty());
        assertEquals(List.of(66L), pictureOnly.imageIds());
    }

    @Test
    void ofNullableKeepsLegacyEmptinessRuleUnchanged() {
        assertNull(RequirementSourceAnchor.ofNullable(null, null, "  "));
        RequirementSourceAnchor kept = RequirementSourceAnchor.ofNullable(5L, 6L, "text");
        assertEquals(1, kept.effectiveSources().size());
        assertNull(kept.anchors());
    }

    @Test
    void legacyConstructorsNeverGrowTheAnchorsComponent() {
        assertNull(new RequirementSourceAnchor(1L, List.of(2L), "e").anchors());
        assertNull(new RequirementSourceAnchor(1L, List.of(2L), "e", List.of(3L)).anchors());
    }
}
