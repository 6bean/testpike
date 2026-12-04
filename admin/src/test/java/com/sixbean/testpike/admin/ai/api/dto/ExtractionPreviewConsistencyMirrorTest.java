package com.sixbean.testpike.admin.ai.api.dto;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Preview mirror contract for the joint consistency channels: the admin view
 * carries ambiguity hits and conflict cards through untouched (the mirror must
 * not drop fields, same posture as the fidelity echo), and a core payload
 * without the channels still reads with null keys so legacy previews drift
 * nothing.
 */
class ExtractionPreviewConsistencyMirrorTest {

    /** Unknown-key tolerance mirrors the Spring Boot default used on the
     *  real rest door; a bare mapper would fail here only. */
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Test
    void viewCarriesConsistencyChannelsFromCoreJson() throws Exception {
        String json = "{\"documentId\":12,\"status\":2,\"page\":1,\"size\":20,\"total\":1,"
                + "\"items\":[{\"id\":1,\"title\":\"联合需求点甲\",\"acceptanceCriteria\":\"响应不超过5秒\","
                + "\"chapter\":\"章一\",\"confidence\":0.9,\"selected\":false,\"requirementId\":null,"
                + "\"evidence\":\"逐字摘录甲\",\"chunkId\":null,\"anchorSources\":null,"
                + "\"ambiguity\":[\"尽量\",\"及时\"],"
                + "\"conflict\":[{\"title\":\"联合需求点甲\",\"documentIds\":[777,888],"
                + "\"clash\":[{\"documentId\":777,\"expression\":\"不超过5秒\","
                + "\"bound\":\"upper\",\"unit\":\"s\"},"
                + "{\"documentId\":888,\"expression\":\"至少10秒\",\"bound\":\"lower\",\"unit\":\"s\"}],"
                + "\"resolvedDocumentId\":777},"
                + "{\"title\":\"联合需求点乙\",\"documentIds\":[777,888],\"clash\":[]}]}],"
                + "\"reviewFlagThreshold\":0.6,\"uncoveredChunkCount\":0,\"uncoveredChunkIds\":[],"
                + "\"dimensionSuggestions\":[]}";

        ExtractionPreviewView view = mapper.readValue(json, ExtractionPreviewView.class);
        ExtractionItemView row = view.items().get(0);

        assertEquals(List.of("尽量", "及时"), row.ambiguity());
        assertEquals(2, row.conflict().size());
        assertEquals("联合需求点甲", row.conflict().get(0).title());
        assertEquals(List.of(777L, 888L), row.conflict().get(0).documentIds());
        assertEquals("upper", row.conflict().get(0).clash().get(0).bound());
        assertEquals("至少10秒", row.conflict().get(0).clash().get(1).expression());
        assertEquals(777L, row.conflict().get(0).resolvedDocumentId(),
                "adopted face marker must survive the mirror intact");
        assertNull(row.conflict().get(1).resolvedDocumentId(),
                "a card nobody adopted yet must read null, never a borrowed id");
    }

    @Test
    void viewCarriesSourceShapeAndMergeCandidateScopes() throws Exception {
        String json = "{\"documentId\":41,\"status\":2,\"page\":1,\"size\":20,\"total\":4,"
                + "\"items\":[],\"reviewFlagThreshold\":0.6,\"uncoveredChunkCount\":0,"
                + "\"uncoveredChunkIds\":[],\"dimensionSuggestions\":[],\"assetCandidates\":3,"
                + "\"mergeCandidateGroups\":[{\"representativeId\":11,\"representativeTitle\":\"logout works\","
                + "\"memberIds\":[11,12]}]}";

        ExtractionPreviewView view = mapper.readValue(json, ExtractionPreviewView.class);

        assertEquals(3, view.assetCandidates(),
                "the source-shape count must survive the mirror or the preview hint never shows");
        assertEquals(1, view.mergeCandidateGroups().size());
        assertEquals(11L, view.mergeCandidateGroups().get(0).representativeId());
        assertEquals("logout works", view.mergeCandidateGroups().get(0).representativeTitle());
        assertEquals(List.of(11L, 12L), view.mergeCandidateGroups().get(0).memberIds());
    }

    @Test
    void legacyCorePayloadReadsWithNullChannels() throws Exception {
        String json = "{\"documentId\":3,\"status\":2,\"page\":1,\"size\":20,\"total\":1,"
                + "\"items\":[{\"id\":1,\"title\":\"单源\",\"acceptanceCriteria\":\"旧\","
                + "\"chapter\":\"章\",\"confidence\":0.9,\"selected\":true,\"requirementId\":9,"
                + "\"evidence\":null,\"chunkId\":4,\"anchorSources\":null}],\"reviewFlagThreshold\":0.6,"
                + "\"uncoveredChunkCount\":0,\"uncoveredChunkIds\":[],\"dimensionSuggestions\":[]}";

        ExtractionPreviewView view = mapper.readValue(json, ExtractionPreviewView.class);
        ExtractionItemView row = view.items().get(0);

        assertNull(row.ambiguity(), "no channel on the payload means no channel on the view");
        assertNull(row.conflict());
        assertEquals("单源", row.title());
    }
}
