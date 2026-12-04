package com.sixbean.testpike.aiservice.doc.domain.component;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fusion rule set for the picture-augmented Map round: chunks with an
 * effective match gain a labeled summary section, chunks without one keep
 * their content byte-identical, the per-chunk ceiling bounds how many cards
 * ride, and cards past the character budget degrade to a citable anchor
 * reference instead of a mid-sentence cut.
 */
class PrototypeContextInjectorTest {

    private static Map<String, Object> chunk(long id, String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("content", content);
        return m;
    }

    private static Map<String, Object> digest(long chunkId, long imageId, String summary) {
        Map<String, Object> m = new HashMap<>();
        m.put("chunkId", chunkId);
        m.put("imageId", imageId);
        m.put("summary", summary);
        return m;
    }

    @Test
    void linkedChunkGainsLabeledSummarySectionWithCitableAnchor() {
        List<Map<String, Object>> chunks = new ArrayList<>(List.of(chunk(7L, "prose body")));
        PrototypeContextInjector.inject(chunks,
                List.of(digest(7L, 12L, "page: checkout; fields: qty")), 3, 1200);
        String out = (String) chunks.get(0).get("content");
        assertTrue(out.startsWith("prose body"), "original prose stays in front");
        assertTrue(out.contains(PrototypeContextInjector.SECTION_HEAD), "labeled section appears");
        assertTrue(out.contains("[img#12]"), "source picture anchor is citable");
        assertTrue(out.contains("page: checkout"), "summary card body rides the block");
    }

    @Test
    void unmatchedChunkStaysByteIdentical() {
        List<Map<String, Object>> chunks = new ArrayList<>(List.of(chunk(9L, "untouched text")));
        PrototypeContextInjector.inject(chunks, List.of(digest(7L, 12L, "other chunk")), 3, 1200);
        assertEquals("untouched text", chunks.get(0).get("content"));
    }

    @Test
    void emptyDigestsNeverMutateContent() {
        List<Map<String, Object>> chunks = new ArrayList<>(List.of(chunk(7L, "legacy flow")));
        PrototypeContextInjector.inject(chunks, List.of(), 3, 1200);
        PrototypeContextInjector.inject(chunks, null, 3, 1200);
        assertEquals("legacy flow", chunks.get(0).get("content"));
    }

    @Test
    void perChunkCeilingKeepsHighestRankedCardsOnly() {
        List<Map<String, Object>> digests = new ArrayList<>();
        for (long i = 1; i <= 5; i++) {
            digests.add(digest(7L, i, "card-" + i));
        }
        List<Map<String, Object>> chunks = new ArrayList<>(List.of(chunk(7L, "body")));
        PrototypeContextInjector.inject(chunks, digests, 2, 1200);
        String out = (String) chunks.get(0).get("content");
        assertTrue(out.contains("card-1") && out.contains("card-2"), "first two ranked cards ride");
        assertFalse(out.contains("[img#3] card-3"), "beyond the ceiling nothing enters the block");
    }

    @Test
    void overBudgetCardsExternalizeToReferenceInsteadOfCuttingText() {
        List<Map<String, Object>> chunks = new ArrayList<>(List.of(chunk(7L, "body")));
        // budget of 16: "[img#12] " (9) + "AAAA" (4) fits; the second card's
        // "[img#13] " + body exceeds it, so its body is externalized while the
        // anchor stays citable — an over-budget first card likewise degrades
        // to anchor-only rather than entering half-cut (never a silent drop)
        PrototypeContextInjector.inject(chunks,
                List.of(digest(7L, 12L, "AAAA"), digest(7L, 13L, "BBBBBBBBBBBBBBBBBBBB")),
                3, 16);
        String out = (String) chunks.get(0).get("content");
        assertTrue(out.contains("[img#12] AAAA"), "the first card fits the budget and rides full");
        assertTrue(out.contains("[img#13]"), "the over-budget card keeps a citable anchor");
        assertFalse(out.contains("[img#13] B"), "its body is externalized, never half-cut");
        List<Map<String, Object>> tight = new ArrayList<>(List.of(chunk(7L, "body")));
        PrototypeContextInjector.inject(tight, List.of(digest(7L, 21L, "CCCCCCCC")), 3, 4);
        String tightOut = (String) tight.get(0).get("content");
        assertTrue(tightOut.contains("[img#21]"), "anchor survives even when no card fits");
        assertFalse(tightOut.contains("CCCCCCCC"), "over-budget body never enters half-cut");
    }

    @Test
    void hostileShapeRowsAreSkippedNotThrown() {
        List<Map<String, Object>> chunks = new ArrayList<>(List.of(chunk(7L, "body")));
        Map<String, Object> broken = new HashMap<>();
        broken.put("chunkId", "not-a-number");
        broken.put("imageId", 1L);
        broken.put("summary", "x");
        PrototypeContextInjector.inject(chunks, List.of(broken), 3, 1200);
        assertEquals("body", chunks.get(0).get("content"));
    }
}
