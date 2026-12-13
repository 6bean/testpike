package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ConfirmExtractionResult;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.ExtractionPreview;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.support.SysConfigSwitchFixture;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * both confirm doors share one evidence-anchor gate. With
 * a preview item whose evidence never resolved to a source chunk is held
 * back from landing, so every requirement row minted by confirm keeps a
 * non-empty chunkIds anchor (the 100% contract: an injected anchorless
 * preview row must turn red). The gate stands unconditional now: a
 * residual config row for the retired key changes nothing.
 * <p>Runs against the real dev database — no mocks. Fixtures build their own
 * rows and sweep by id (R37: shipped baseline tables are never truncated);
 * the flip test plants and then deletes the retired key's residual row.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class DocumentExtractionConfirmAnchorGateTest {

    @Autowired
    private DocumentExtractionTestRig rig;
    @Autowired
    private ConfigService configService;

    @AfterEach
    void cleanUpFixtures() {
        rig.restoreFixtureState();
    }

    private void preparingExtractedDoc(List<ExtractionItem> items) {
        rig.preparingExtractedDoc("证据锚确认闸项目", items);
    }

    private int landedRowCount() {
        Integer rows = rig.jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_requirement WHERE source_id = ?",
                Integer.class, "doc:" + rig.docId);
        return rows == null ? 0 : rows;
    }

    /** The full-store door: an anchored item lands with its chunkIds written
     *  through to tp_requirement.source_anchor; an injected anchorless item
     *  never lands (the 100% non-empty anchor contract turns red otherwise). */
    @Test
    void confirmAllRefusesPlantedAnchorlessItemAndKeepsAnchorComplete() {
        preparingExtractedDoc(List.of(
                new ExtractionItem(0, "锚定需求点甲", "验收甲", "章一", 0.9, false, null,
                        "逐字摘录甲", 4001L),
                new ExtractionItem(0, "植入无锚需求点乙", "验收乙", "章一", 0.9, false, null)));

        ConfirmExtractionResult result = rig.extractionService.confirmAllExtraction(1L, rig.docId);

        assertEquals(1, result.createdCount(), "only the anchored item lands");
        assertEquals(1, result.skipped(), "the anchorless item is held back as a skip");
        assertEquals(1, landedRowCount(), "no second row behind the reviewer's back");
        Integer withNonEmptyAnchor = rig.jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_requirement WHERE source_id = ? "
                        + "AND jsonb_array_length(source_anchor -> 'chunkIds') > 0",
                Integer.class, "doc:" + rig.docId);
        assertEquals(1, withNonEmptyAnchor,
                "every landed row keeps a non-empty chunkIds anchor (100% contract)");
        Integer heldRows = rig.jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_requirement WHERE source_id = ? AND title = ?",
                Integer.class, "doc:" + rig.docId, "植入无锚需求点乙");
        assertEquals(0, heldRows,
                "an injected anchorless preview row must never become a requirement");
    }

    /** Both doors delegate to the same transaction, so the checked door holds
     *  the anchorless item through the very same single-source gate. */
    @Test
    void checkedDoorRefusesAnchorlessItemThroughTheSameGate() {
        preparingExtractedDoc(List.of(
                new ExtractionItem(0, "勾选门锚定需求点", "验收甲", "章一", 0.9, false, null,
                        "逐字摘录甲", 4002L),
                new ExtractionItem(0, "勾选门无锚需求点", "验收乙", "章一", 0.9, false, null)));
        ExtractionPreview preview = rig.extractionService.extraction(rig.docId, 1, 10);

        ConfirmExtractionResult result = rig.extractionService.confirmExtraction(
                1L, rig.docId, List.copyOf(preview.items()));

        assertEquals(1, result.createdCount(), "the anchored checked item lands");
        assertEquals(1, result.skipped(), "the anchorless checked item is held back");
        assertEquals(1, landedRowCount());
    }

    /** Retired-switch posture: a residual "false" row for the old key no
     *  longer restores the legacy landing face — the anchorless item stays
     *  held back. The planted row is swept by this test itself (R93: a test
     *  only ever deletes rows it created). */
    @Test
    void retiredSwitchFalseRowNoLongerRestoresLegacyLandingFace() {
        SysConfigSwitchFixture.upsert(rig.jdbcTemplate, configService,
                "ai.doc.anchor-required.enabled", "false",
                "系统", "string", "retired key kept as residue by this flip test"); // no-cjk-keep: shipped group column
        try {
            preparingExtractedDoc(List.of(
                    new ExtractionItem(0, "残行锚定需求点", "验收甲", "章一", 0.9, false, null, // no-cjk-keep: zh business-content fixture
                            "逐字摘录甲", 4003L), // no-cjk-keep: zh business-content fixture
                    new ExtractionItem(0, "残行无锚需求点", "验收乙", "章一", 0.9, false, null))); // no-cjk-keep: zh business-content fixture

            ConfirmExtractionResult result = rig.extractionService.confirmAllExtraction(1L, rig.docId);

            assertEquals(1, result.createdCount(),
                    "a residual false row must not resurrect the legacy landing face");
            assertEquals(1, result.skipped(), "the anchorless item is still held back");
            assertEquals(1, landedRowCount());
        } finally {
            rig.jdbcTemplate.update("DELETE FROM tp_sys_config WHERE config_key='ai.doc.anchor-required.enabled'");
        }
    }
}
