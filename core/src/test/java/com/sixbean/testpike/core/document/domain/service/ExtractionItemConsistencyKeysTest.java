package com.sixbean.testpike.core.document.domain.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ConfirmExtractionResult;
import com.sixbean.testpike.core.document.api.dto.ExtractionConflictCard;
import com.sixbean.testpike.core.document.api.dto.ExtractionConflictClash;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.ExtractionPreview;
import com.sixbean.testpike.core.requirement.api.dto.RequirementAnchorSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Joint consistency channels on the persistence plane: the two keys the
 * producer-side scanner grows on folded rows ({@code ambiguity} hits and the
 * per-item {@code conflict} cards) ride the write-back, the preview read door
 * and both rebuild sites (confirm, idempotent-title merge) without loss.
 * Zero-drift face: rows built through the legacy constructors and extraction
 * JSON stored before the channels existed read back with null keys, so a
 * single-document preview never grows either branch.
 * <p>Runs against the real slot database - no mocks. Fixtures build their own
 * rows and sweep by id (R37: shipped baseline tables are never truncated).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class ExtractionItemConsistencyKeysTest {

    @Autowired
    private DocumentExtractionTestRig rig;
    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void cleanUpFixtures() {
        rig.restoreFixtureState();
    }

    private void preparingExtractedDoc(List<ExtractionItem> items) {
        rig.preparingExtractedDoc("联合一致性键项目", items);
    }

    private static ExtractionItem jointMarkedItem() {
        return new ExtractionItem(0,
                "联合需求点甲", "响应不超过5秒", "章一", 0.9, false, null,
                "逐字摘录甲", null,
                List.of(new RequirementAnchorSource(777L, List.of(11L), "原文行甲")),
                List.of("尽量", "及时"),
                List.of(new ExtractionConflictCard("联合需求点甲",
                        List.of(777L, 888L),
                        List.of(new ExtractionConflictClash(777L, "不超过5秒", "upper", "s"),
                                new ExtractionConflictClash(888L, "至少10秒", "lower", "s")))));
    }

    /** Write-back then preview read: both channels come back value-equal,
     *  cards keep the clash faces in booked order. */
    @Test
    void jointMarksSurviveWriteAndPreviewReadBack() {
        preparingExtractedDoc(List.of(jointMarkedItem()));

        ExtractionPreview preview = rig.extractionService.extraction(rig.docId, 1, 20);

        ExtractionItem row = preview.items().get(0);
        assertEquals(List.of("尽量", "及时"), row.ambiguity());
        assertEquals(1, row.conflict().size());
        assertEquals("联合需求点甲", row.conflict().get(0).title());
        assertEquals(List.of(777L, 888L), row.conflict().get(0).documentIds());
        assertEquals(2, row.conflict().get(0).clash().size());
        assertEquals("不超过5秒", row.conflict().get(0).clash().get(0).expression());
        assertEquals("lower", row.conflict().get(0).clash().get(1).bound());
        assertEquals("s", row.conflict().get(0).clash().get(1).unit());
    }

    /** Wire-shape contract: the literal JSON the producer side grows on
     *  folded rows (markItems) deserializes into the typed channels with no
     *  renamed or dropped key, small ints widening to Long on id lists. */
    @Test
    void producerWireShapeDeserializesIntoTypedKeys() throws Exception {
        String json = "[{\"id\":0,\"title\":\"联合需求点乙\",\"acceptanceCriteria\":\"a\","
                + "\"ambiguity\":[\"尽量\"],"
                + "\"conflict\":[{\"title\":\"联合需求点乙\",\"documentIds\":[777,888],"
                + "\"clash\":[{\"documentId\":777,\"expression\":\"不超过5秒\","
                + "\"bound\":\"upper\",\"unit\":\"s\"}]}]}]";

        List<ExtractionItem> items = objectMapper.readValue(json,
                new TypeReference<List<ExtractionItem>>() {
                });

        assertEquals(List.of("尽量"), items.get(0).ambiguity());
        assertEquals(888L, items.get(0).conflict().get(0).documentIds().get(1));
        assertEquals("s", items.get(0).conflict().get(0).clash().get(0).unit());
        assertNull(items.get(0).anchorSources(), "absent channels stay null, never fabricated");
    }

    /** Legacy forms read back with null channels: the old constructors never
     *  grow them, and extraction JSON written before these channels existed
     *  entirely) still deserializes instead of falling to the empty preview. */
    @Test
    void legacyFormsKeepNullChannelsAndOldRowsStillReadBack() {
        preparingExtractedDoc(List.of(new ExtractionItem(0,
                "单源需求点", "验收单", "章一", 0.9, false, null,
                "逐字摘录单", 4001L)));

        ExtractionPreview preview = rig.extractionService.extraction(rig.docId, 1, 20);
        assertNull(preview.items().get(0).ambiguity());
        assertNull(preview.items().get(0).conflict());

        String preChannelRow = "[{\"id\":1,\"title\":\"前代行\",\"acceptanceCriteria\":\"旧\","
                + "\"chapter\":\"章\",\"confidence\":0.8,\"selected\":false,"
                + "\"requirementId\":null,\"evidence\":\"逐字\",\"chunkId\":4001}]";
        int swapped = rig.jdbcTemplate.update(
                "UPDATE tp_document SET extraction_json = ?::jsonb WHERE id = ?",
                preChannelRow, rig.docId);
        assertEquals(1, swapped);

        ExtractionPreview legacy = rig.extractionService.extraction(rig.docId, 1, 20);
        assertEquals(1, legacy.items().size(), "pre-channel rows never read as an empty preview");
        assertNull(legacy.items().get(0).ambiguity());
        assertNull(legacy.items().get(0).conflict());
    }

    /** Both rebuild sites carry the channels: the row rewritten after a
     *  confirm keeps the marks, and a second generation whose fresh duplicate
     *  loses to the confirmed row keeps them through the merge rebuild. */
    @Test
    void confirmAndMergeRebuildCarryTheChannels() {
        preparingExtractedDoc(List.of(jointMarkedItem()));

        ConfirmExtractionResult result = rig.extractionService.confirmAllExtraction(1L, rig.docId);
        assertEquals(1, result.createdCount());

        String stored = rig.jdbcTemplate.queryForObject(
                "SELECT extraction_json::text FROM tp_document WHERE id = ?", String.class, rig.docId);
        assertTrue(stored.contains("\"ambiguity\""), "confirm rebuild keeps the hits");
        assertTrue(stored.contains("\"conflict\""), "confirm rebuild keeps the cards");

        String token2 = UUID.randomUUID().toString();
        ExtractionPreviewFixtures.armExtracting(rig.jdbcTemplate, rig.docId, token2);
        rig.extractionService.writeExtractionResult(rig.docId,
                List.of(new ExtractionItem(0, "联合需求点甲", "响应不超过5秒", "章一",
                        0.7, false, null, "逐字摘录甲", null)), token2);

        ExtractionPreview after = rig.extractionService.extraction(rig.docId, 1, 20);
        ExtractionItem kept = after.items().stream()
                .filter(i -> "联合需求点甲".equals(i.title())).findFirst().orElseThrow();
        assertNotNull(kept.requirementId(), "the confirmed row wins the title merge");
        assertEquals(List.of("尽量", "及时"), kept.ambiguity());
        assertEquals(1, kept.conflict().size());
    }
}
