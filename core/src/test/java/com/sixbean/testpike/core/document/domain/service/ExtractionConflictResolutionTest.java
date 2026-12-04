package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ExtractionConflictCard;
import com.sixbean.testpike.core.document.api.dto.ExtractionConflictClash;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.ExtractionPreview;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.sql.Timestamp;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Adoption door for booked cross-document conflict cards: choosing a face
 * rewrites the preview row's acceptance criteria to the chosen verbatim
 * expression, pins the adopted document id on the card (the card stays on the
 * item and reads as closed, never silently deleted) and replays as a zero
 * write. Rejections name the offending input and the recovery entry so the
 * reviewer is never left guessing. Legacy previews without any booked card
 * stay byte-identical through the door.
 * <p>Runs against the real slot database - no mocks. Fixtures build their own
 * rows and sweep by id (R37: shipped baseline tables are never truncated).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class ExtractionConflictResolutionTest {

    @Autowired
    private DocumentExtractionTestRig rig;

    @AfterEach
    void cleanUpFixtures() {
        rig.restoreFixtureState();
    }

    private static final String CARD_TITLE = "响应阈值冲突";

    private static ExtractionItem cardedItem() {
        return new ExtractionItem(0, "联合需求点丙", "响应不超过5秒", "章一", 0.9, false, null,
                "逐字摘录丙", null, null,
                List.of("尽量"),
                List.of(new ExtractionConflictCard(CARD_TITLE, List.of(777L, 888L),
                        List.of(new ExtractionConflictClash(777L, "响应不超过5秒", "upper", "s"),
                                new ExtractionConflictClash(888L, "响应不超过10秒", "upper", "s")))));
    }

    private static ExtractionItem plainItem() {
        return new ExtractionItem(0, "无关需求点丁", "验收丁", "章二", 0.8, false, null,
                "逐字摘录丁", null);
    }

    private String previewJson() {
        return rig.jdbcTemplate.queryForObject(
                "SELECT extraction_json::text FROM tp_document WHERE id = ?",
                String.class, rig.docId);
    }

    private Timestamp updatedAt() {
        return rig.jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tp_document WHERE id = ?",
                Timestamp.class, rig.docId);
    }

    /** Chosen face lands on the clashing row; the card stays with the adopted
     *  document id; rows without this card are not touched at all. */
    @Test
    void adoptedFaceBecomesCriteriaAndCardReadsClosed() {
        rig.preparingExtractedDoc("矛盾裁定场景", List.of(cardedItem(), plainItem()));

        rig.extractionService.resolveExtractionConflict(rig.docId, CARD_TITLE, 888L);

        ExtractionPreview preview = rig.extractionService.extraction(rig.docId, 1, 20);
        ExtractionItem adopted = preview.items().stream()
                .filter(i -> "联合需求点丙".equals(i.title())).findFirst().orElseThrow();
        assertEquals("响应不超过10秒", adopted.acceptanceCriteria());
        assertEquals(1, adopted.conflict().size());
        assertEquals(888L, adopted.conflict().get(0).resolvedDocumentId());
        assertEquals(CARD_TITLE, adopted.conflict().get(0).title());
        assertEquals(List.of("尽量"), adopted.ambiguity(), "other channels ride along untouched");

        ExtractionItem other = preview.items().stream()
                .filter(i -> "无关需求点丁".equals(i.title())).findFirst().orElseThrow();
        assertEquals("验收丁", other.acceptanceCriteria());
        assertNull(other.conflict(), "rows without the booked card never grow one");
    }

    /** Unknown card title is an honest refusal naming the input value and the
     *  recovery entry, not a silent no-op. */
    @Test
    void unknownCardTitleRefusesNamingTheInput() {
        rig.preparingExtractedDoc("矛盾裁定拒件", List.of(cardedItem()));

        ServiceException error = assertThrows(ServiceException.class, () ->
                rig.extractionService.resolveExtractionConflict(rig.docId, "不存在的矛盾", 777L));
        assertTrue(error.getMessage().contains("不存在的矛盾"), error.getMessage());
    }

    /** A document outside the card's faces is refused with the id named; the
     *  preview keeps both faces and the old criteria. */
    @Test
    void faceOutsideTheCardRefusesNamingTheDocument() {
        rig.preparingExtractedDoc("矛盾裁定越界", List.of(cardedItem()));
        String before = previewJson();

        ServiceException error = assertThrows(ServiceException.class, () ->
                rig.extractionService.resolveExtractionConflict(rig.docId, CARD_TITLE, 999L));
        assertTrue(error.getMessage().contains("999"), error.getMessage());
        assertEquals(before, previewJson(), "a refused adoption never rewrites the preview");
    }

    /** Replaying the same adoption is a zero write: stored JSON and the row's
     *  updated_at both stay frozen (idempotent door, R72 replay form). */
    @Test
    void replayOfSameAdoptionWritesNothing() {
        rig.preparingExtractedDoc("矛盾裁定重放", List.of(cardedItem()));
        rig.extractionService.resolveExtractionConflict(rig.docId, CARD_TITLE, 888L);
        String json = previewJson();
        Timestamp stamp = updatedAt();

        rig.extractionService.resolveExtractionConflict(rig.docId, CARD_TITLE, 888L);

        assertEquals(json, previewJson());
        assertEquals(stamp, updatedAt(), "replay must not fake a fresh change timestamp");
    }

    /** Changing the mind re-adopts: the second choice rewrites criteria and
     *  moves the pinned document id, still keeping the card on the row. */
    @Test
    void secondAdoptionOverwritesTheFirst() {
        rig.preparingExtractedDoc("矛盾裁定改判", List.of(cardedItem()));
        rig.extractionService.resolveExtractionConflict(rig.docId, CARD_TITLE, 888L);

        rig.extractionService.resolveExtractionConflict(rig.docId, CARD_TITLE, 777L);

        ExtractionPreview preview = rig.extractionService.extraction(rig.docId, 1, 20);
        ExtractionItem row = preview.items().get(0);
        assertEquals("响应不超过5秒", row.acceptanceCriteria());
        assertEquals(777L, row.conflict().get(0).resolvedDocumentId());
    }

    /** Pre-conflict previews (rows booked before the channels existed) stay
     *  byte-identical through a refused door — zero-drift guard. */
    @Test
    void legacyPreviewWithoutCardsIsUntouched() {
        rig.preparingExtractedDoc("单源零漂移", List.of(plainItem()));
        String before = previewJson();

        assertThrows(ServiceException.class, () ->
                rig.extractionService.resolveExtractionConflict(rig.docId, CARD_TITLE, 777L));

        assertEquals(before, previewJson());
    }
}
