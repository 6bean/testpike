package com.sixbean.testpike.admin.knowledge.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Guards the admin bridge shape for the knowledge rebuild result: the
 * oversized-row skips reported by ai-service (KB-REBUILD-OVERSIZE) must
 * survive deserialization into the view the frontend consumes, otherwise a
 * partially applied rebuild looks fully successful to the operator.
 */
class KnowledgeRebuildResultViewTest {

    private static final String AI_SERVICE_PAYLOAD = """
            {"repairedDocIds":[11,12],
             "orphanDeletedDocIds":[21],
             "ledgerActiveRows":30,
             "vectorRowsAfter":44,
             "skippedUnchanged":41,
             "skippedOversized":[
               {"docId":8639,"title":"TEST_SPEC","contentChars":139125},
               {"docId":8700,"title":"long design doc","contentChars":70000}]}
            """;

    @Test
    void deserializesSkippedOversizedRowsFromAiServicePayload() throws Exception {
        KnowledgeRebuildResultView view =
                new ObjectMapper().readValue(AI_SERVICE_PAYLOAD, KnowledgeRebuildResultView.class);

        assertEquals(2, view.repairedDocIds().size());
        assertEquals(2, view.skippedOversized().size());
        KnowledgeOversizedSkipView first = view.skippedOversized().get(0);
        assertEquals(8639L, first.docId());
        assertEquals("TEST_SPEC", first.title());
        assertEquals(139125, first.contentChars());
        assertEquals(41, view.skippedUnchanged());
    }

    @Test
    void legacyPayloadWithoutSkippedFieldYieldsEmptyList() throws Exception {
        String legacy = """
                {"repairedDocIds":[],"orphanDeletedDocIds":[],
                 "ledgerActiveRows":0,"vectorRowsAfter":0}
                """;
        KnowledgeRebuildResultView view =
                new ObjectMapper().readValue(legacy, KnowledgeRebuildResultView.class);
        assertEquals(0, view.skippedOversized().size());
        assertEquals(0, view.skippedUnchanged());
    }
}
