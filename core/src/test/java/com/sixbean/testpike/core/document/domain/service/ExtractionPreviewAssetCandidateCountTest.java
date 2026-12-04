package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.ExtractionPreview;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Asset-layer candidate count echoed by the extraction preview.
 * <p>
 * The preview must tell a reviewer how many rows read as asset-layer material
 * (element anchor, field definition, document meta) so the human adoption
 * decision starts from a signal. The count is read-only: no row is dropped or
 * rewritten, and it covers the whole generation rather than the current page.
 * The chapter signal counts too, because meta paragraphs read as plain
 * statements and only their chapter marks them.
 * <p>
 * Fixture texts stay in Chinese on purpose: the shared shape judge keys on the
 * wording of the requirement corpus, so an English fixture would not exercise
 * the precedence order at all.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class ExtractionPreviewAssetCandidateCountTest {

    @Autowired
    private DocumentExtractionService extractionService;
    @Autowired
    private DocumentService documentService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long projectId;
    private Long docId;

    @AfterEach
    void cleanUpFixtures() {
        ExtractionPreviewFixtures.cleanDocsFixtures(jdbcTemplate, projectId, docId);
        docId = null;
        projectId = null;
    }

    private static ExtractionItem item(String title, String acceptance, String chapter) {
        return new ExtractionItem(0, title, acceptance, chapter, 0.9, false, null);
    }

    private long preparingDoc() {
        ExtractionPreviewFixtures.Docs docs = ExtractionPreviewFixtures.preparingDoc(
                "asset candidate project", projectService, documentService, jdbcTemplate);
        projectId = docs.projectId();
        docId = docs.docId();
        ExtractionPreviewFixtures.armExtracting(jdbcTemplate, docId, UUID.randomUUID().toString());
        return docId;
    }

    /** Owner token armed by {@link #preparingDoc()}; writeback needs the live one. */
    private String liveToken() {
        return jdbcTemplate.query(
                "SELECT extract_token FROM tp_document WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, docId);
    }

    private static List<ExtractionItem> mixedItems() {
        return List.of(
                item("详情页提供备注字段", "", "订单管理"), // no-cjk-keep: CJK requirement corpus fixture
                item("备注长度不超过500字符", "超长时禁止提交", "订单管理"), // no-cjk-keep: CJK requirement corpus fixture
                item("整体说明", "本系统为共享基线", "编写目的"), // no-cjk-keep: CJK requirement corpus fixture
                item("提交订单后提示库存不足", "提交订单返回库存不足提示", "下单流程")); // no-cjk-keep: CJK requirement corpus fixture
    }

    @Test
    void previewCountsAssetCandidatesAndKeepsEveryRow() {
        preparingDoc();
        extractionService.writeExtractionResult(docId, mixedItems(), liveToken());

        ExtractionPreview preview = extractionService.extraction(docId, 1, 20);
        assertEquals(4, preview.total(), "counting must never drop a row: all four stay in the preview");
        assertEquals(4, preview.items().size(), "the whole page comes back, no row missing");
        assertEquals(3, preview.assetCandidates(),
                "element anchor, field definition and chapter-marked meta count; behaviour row does not");
    }

    @Test
    void candidateCountCoversTheWholeGenerationNotTheCurrentPage() {
        preparingDoc();
        extractionService.writeExtractionResult(docId, mixedItems(), liveToken());

        ExtractionPreview firstPage = extractionService.extraction(docId, 1, 1);
        assertEquals(1, firstPage.items().size(), "a one-row page returns exactly one row");
        assertEquals(3, firstPage.assetCandidates(),
                "the count is pagination independent and spans the whole generation");
    }

    @Test
    void businessOnlyGenerationCountsZero() {
        preparingDoc();
        extractionService.writeExtractionResult(docId, List.of(
                item("提交订单后提示库存不足", "提交订单返回库存不足提示", "下单流程"), // no-cjk-keep: CJK requirement corpus fixture
                item("保存草稿后列表出现新行", "保存草稿成功并出现在列表首行", "下单流程")), liveToken()); // no-cjk-keep: CJK requirement corpus fixture

        ExtractionPreview preview = extractionService.extraction(docId, 1, 20);
        assertEquals(0, preview.assetCandidates(), "behaviour-only generations raise no hint, no noise");
        assertTrue(preview.total() >= 2, "rows are still all present");
    }
}
