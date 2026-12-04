package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ConfirmExtractionResult;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.requirement.api.dto.RequirementAnchorSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Joint-extraction multi-source anchor landing: an item carrying the
 * producer-side anchorSources channel (one entry per contributing document
 * of a document set, stamped by EvidenceChunkMatcher.attachAnchorSources)
 * passes the anchor gate through those entries and lands them verbatim as
 * the source_anchor "anchors" array, so the generation chain can walk every
 * source document of a set requirement. Entries that point at no block are
 * dropped (shape-invalid: null documentId or empty chunkIds); when nothing
 * valid remains the item counts as anchorless and the gate holds it back.
 * A preview item without the channel keeps byte-for-byte the legacy anchor
 * key set - no "anchors" branch is ever grown for it.
 * <p>Runs against the real slot database - no mocks. Fixtures build their
 * own rows and sweep by id (R37: shipped baseline tables are never
 * truncated); the switch row is factory seed, cleanup only restores it.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class DocumentExtractionConfirmMultiSourceAnchorTest {

    @Autowired
    private DocumentExtractionTestRig rig;

    @AfterEach
    void cleanUpFixtures() {
        rig.restoreFixtureState();
    }

    private void preparingExtractedDoc(List<ExtractionItem> items) {
        rig.preparingExtractedDoc("联合多源锚项目", items);
    }

    /** A joint item with no single-document chunk anchor lands through the
     *  multi-source channel and its anchors array is written verbatim, in
     *  first-attribution order, with ascending chunk id lists. */
    @Test
    void jointItemWithoutChunkIdLandsWithAnchorsArray() {
        preparingExtractedDoc(List.of(new ExtractionItem(0,
                "联合需求点甲", "验收甲", "章一", 0.9, false, null,
                "逐字摘录甲", null,
                List.of(new RequirementAnchorSource(777L, List.of(11L, 12L), "原文行甲"),
                        new RequirementAnchorSource(888L, List.of(21L), "原文行乙")))));

        ConfirmExtractionResult result = rig.extractionService.confirmAllExtraction(1L, rig.docId);

        assertEquals(1, result.createdCount(),
                "multi-source entries satisfy the anchor gate without a single chunkId");
        Integer rows = rig.jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_requirement WHERE source_id = ? "
                        + "AND jsonb_array_length(source_anchor -> 'anchors') = 2",
                Integer.class, "doc:" + rig.docId);
        assertEquals(1, rows, "both contributing documents land as anchors entries");
        List<Map<String, Object>> parts = rig.jdbcTemplate.queryForList(
                "SELECT source_anchor -> 'anchors' -> 0 ->> 'documentId' AS firstDoc,"
                        + " jsonb_array_length(source_anchor -> 'anchors' -> 0 -> 'chunkIds') AS firstChunks,"
                        + " source_anchor -> 'anchors' -> 1 ->> 'documentId' AS secondDoc,"
                        + " source_anchor -> 'anchors' -> 0 ->> 'evidence' AS firstEvidence"
                        + " FROM tp_requirement WHERE source_id = ?",
                "doc:" + rig.docId);
        assertEquals("777", String.valueOf(parts.get(0).get("firstDoc")));
        assertEquals(2, ((Number) parts.get(0).get("firstChunks")).intValue());
        assertEquals("888", String.valueOf(parts.get(0).get("secondDoc")));
        assertEquals("原文行甲", String.valueOf(parts.get(0).get("firstEvidence")));
    }

    /** Shape-invalid entries (null documentId, empty chunk list) are dropped
     *  server-side; the remaining valid entries still satisfy the gate. */
    @Test
    void shapeInvalidEntriesAreDroppedAndValidOnesLand() {
        preparingExtractedDoc(List.of(new ExtractionItem(0,
                "联合需求点乙", "验收乙", "章一", 0.9, false, null,
                "逐字摘录乙", null,
                List.of(new RequirementAnchorSource(null, List.of(5L), "无名行"),
                        new RequirementAnchorSource(777L, List.of(), "空块行"),
                        new RequirementAnchorSource(888L, List.of(21L), "原文行丙")))));

        ConfirmExtractionResult result = rig.extractionService.confirmAllExtraction(1L, rig.docId);

        assertEquals(1, result.createdCount(), "one valid entry is enough to pass the gate");
        Integer kept = rig.jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_requirement WHERE source_id = ? "
                        + "AND jsonb_array_length(source_anchor -> 'anchors') = 1 "
                        + "AND source_anchor -> 'anchors' -> 0 ->> 'documentId' = '888'",
                Integer.class, "doc:" + rig.docId);
        assertEquals(1, kept, "only the block-pointing entry survives sanitisation");
    }

    /** All-invalid entries equal no anchor at all: the gate holds the item
     *  back exactly like a chunk-less anchorless legacy preview row. */
    @Test
    void allEntriesInvalidCountsAsAnchorlessAndIsHeld() {
        preparingExtractedDoc(List.of(new ExtractionItem(0,
                "联合需求点丙", "验收丙", "章一", 0.9, false, null,
                "逐字摘录丙", null,
                List.of(new RequirementAnchorSource(null, List.of(5L), "无名行"),
                        new RequirementAnchorSource(777L, List.of(), "空块行")))));

        ConfirmExtractionResult result = rig.extractionService.confirmAllExtraction(1L, rig.docId);

        assertEquals(0, result.createdCount(), "nothing valid means nothing lands");
        assertEquals(1, result.skipped(), "the item is held as an anchorless skip");
        Integer rows = rig.jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_requirement WHERE source_id = ? AND title = ?",
                Integer.class, "doc:" + rig.docId, "联合需求点丙");
        assertEquals(0, rows);
    }

    /** Zero-drift face: legacy preview items (no channel) keep the exact old
     *  anchor key set - the anchors branch is never grown for them. */
    @Test
    void legacySingleSourceAnchorGrowsNoAnchorsKey() {
        preparingExtractedDoc(List.of(new ExtractionItem(0,
                "单源需求点", "验收单", "章一", 0.9, false, null,
                "逐字摘录单", 4001L)));

        ConfirmExtractionResult result = rig.extractionService.confirmAllExtraction(1L, rig.docId);

        assertEquals(1, result.createdCount());
        Integer legacyShaped = rig.jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_requirement WHERE source_id = ? "
                        + "AND (SELECT count(*) FROM jsonb_object_keys(source_anchor)) = 3 "
                        + "AND source_anchor -> 'chunkIds' @> '[4001]'::jsonb",
                Integer.class, "doc:" + rig.docId);
        assertEquals(1, legacyShaped,
                "single-source rows keep the exact three-key legacy anchor shape: "
                        + "no anchors branch is ever grown for them");
    }
}
