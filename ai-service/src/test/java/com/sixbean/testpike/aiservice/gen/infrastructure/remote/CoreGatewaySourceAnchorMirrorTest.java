package com.sixbean.testpike.aiservice.gen.infrastructure.remote;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Read-side mirror contracts for the core evidence anchor (P batch piece A,
 * second half): the ai-service SourceAnchor must carry the picture branch
 * (imageIds) and the joint branch (anchors[]) exactly as core writes them,
 * and normalise both shapes through the single effectiveSources() point -
 * the mirrored rule of core RequirementSourceAnchor, never a second
 * assembly. Legacy rows (no new keys) keep their exact shape and normalise
 * to one synthesised source; a picture-only anchor normalises to empty.
 */
class CoreGatewaySourceAnchorMirrorTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void jointJsonMapsBothNewBranches() throws Exception {
        String json = "{\"documentId\":1,\"chunkIds\":[11],\"evidence\":\"e\","
                + "\"imageIds\":[7,8],\"anchors\":[{\"documentId\":1,\"chunkIds\":[11],"
                + "\"evidence\":\"e\"},{\"documentId\":2,\"chunkIds\":[21],\"evidence\":\"f\"}]}";
        CoreGateway.SourceAnchor anchor = mapper.readValue(json, CoreGateway.SourceAnchor.class);
        assertEquals(List.of(7L, 8L), anchor.imageIds(), "picture branch lands");
        List<CoreGateway.AnchorSourceBrief> sources = anchor.effectiveSources();
        assertEquals(2, sources.size(), "joint entries answer their own list");
        assertEquals(2L, sources.get(1).documentId());
        assertEquals(List.of(21L), sources.get(1).chunkIds());
        assertEquals("f", sources.get(1).evidence());
    }

    @Test
    void legacyJsonSynthesisesOneSource() throws Exception {
        String json = "{\"documentId\":5,\"chunkIds\":[50],\"evidence\":\"x\"}";
        CoreGateway.SourceAnchor anchor = mapper.readValue(json, CoreGateway.SourceAnchor.class);
        assertNull(anchor.imageIds(), "pre-picture rows grow no imageIds branch");
        assertNull(anchor.anchors(), "pre-joint rows grow no anchors branch");
        List<CoreGateway.AnchorSourceBrief> sources = anchor.effectiveSources();
        assertEquals(1, sources.size(), "legacy shape normalises to one synthesised source");
        assertEquals(5L, sources.get(0).documentId());
        assertEquals(List.of(50L), sources.get(0).chunkIds());
        assertEquals("x", sources.get(0).evidence());
    }

    @Test
    void pictureOnlyAnchorNormalisesToEmptySources() throws Exception {
        String json = "{\"imageIds\":[9]}";
        CoreGateway.SourceAnchor anchor = mapper.readValue(json, CoreGateway.SourceAnchor.class);
        assertTrue(anchor.effectiveSources().isEmpty(),
                "a picture-citation-only anchor cites no text source");
    }

    @Test
    void legacyConstructorsKeepPriorCallShapes() {
        CoreGateway.SourceAnchor three =
                new CoreGateway.SourceAnchor(6L, List.of(60L), "ev");
        assertNull(three.imageIds());
        assertNull(three.anchors());
        CoreGateway.SourceAnchor four =
                new CoreGateway.SourceAnchor(6L, List.of(60L), "ev", List.of(3L));
        assertEquals(List.of(3L), four.imageIds());
        assertNull(four.anchors());
        assertEquals(1, four.effectiveSources().size());
    }
}
