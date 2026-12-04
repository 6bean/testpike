package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.domain.component.extractor.DocxImageFixture;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Asset write-back door of the embedded-picture transcription channel. A
 * booked (done) row is terminal so a late duplicate can never overwrite the
 * summary that downstream matching already consumed; failed rows stay
 * retryable; off-list provenance is refused naming the input and no row
 * moves. Real dev database (chain slot), no mocks; cleanup deletes only rows
 * created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class DocumentImageAssetResultDoorTest {

    @Autowired
    private DocumentService documentService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private Long createdProjectId;

    /** Uploads a .docx carrying two unique pictures and returns the asset ids. */
    private List<Long> harvestAssetIds() throws Exception {
        String code = UUID.randomUUID().toString().substring(0, 8);
        createdProjectId = projectService.create(1L,
                new ProjectCreateInput("内嵌图回执门项目" + code, code, "zh-CN", "P1", null));
        byte[] alpha = DocxImageFixture.png(32, 32, 0x204060);
        byte[] beta = DocxImageFixture.png(64, 48, 0x604020);
        DocumentInfo doc = documentService.upload(1L, createdProjectId,
                "原型规格书-回执门.docx", DocxImageFixture.checkoutFlow(alpha, beta), null);
        return jdbcTemplate.queryForList(
                "SELECT id FROM tp_document_image WHERE document_id = ? ORDER BY para_index",
                Long.class, doc.id());
    }

    private Map<String, Object> assetRow(long assetId) {
        return jdbcTemplate.queryForMap(
                "SELECT transcribe_status, transcript_summary, transcribe_error, transcribe_route"
                        + " FROM tp_document_image WHERE id = ?", assetId);
    }

    @AfterEach
    void tearDown() {
        ScratchProjectCleanup.deleteProjectCascade(jdbcTemplate, createdProjectId);
    }

    @Test
    void successBooksSummaryRouteAndClearsError() throws Exception {
        long assetId = harvestAssetIds().get(0);
        String card = "## 页面名：结算页\n- 导航：顶部返回\n- 字段清单：数量、支付方式\n"
                + "- 操作：提交订单\n- 校验提示：库存不足时置灰";

        assertTrue(documentService.applyImageAssetParseResult(
                assetId, true, card, null, "vision-summary"));

        Map<String, Object> row = assetRow(assetId);
        assertEquals("done", row.get("transcribe_status"));
        assertEquals(card, row.get("transcript_summary"));
        assertEquals("vision-summary", row.get("transcribe_route"));
        assertNull(row.get("transcribe_error"));
    }

    @Test
    void bookedRowRefusesLateDuplicate() throws Exception {
        long assetId = harvestAssetIds().get(0);
        String first = "## 页面名：登录页\n- 导航：无\n- 字段清单：账号、密码\n- 操作：登录\n- 校验提示：密码必填";
        assertTrue(documentService.applyImageAssetParseResult(
                assetId, true, first, null, "vision-summary"));

        boolean overwritten = documentService.applyImageAssetParseResult(
                assetId, true, "第二次迟到的重复回执", null, "ocr-derived");

        assertFalse(overwritten, "a booked asset row is terminal for write-back");
        Map<String, Object> row = assetRow(assetId);
        assertEquals(first, row.get("transcript_summary"));
        assertEquals("vision-summary", row.get("transcribe_route"));
    }

    @Test
    void offListProvenanceIsRefusedNamingTheInput() throws Exception {
        long assetId = harvestAssetIds().get(0);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> documentService.applyImageAssetParseResult(
                        assetId, true, "任意摘要", null, "hyper-vision"));
        assertTrue(refusal.getMessage().contains("hyper-vision"),
                "the refusal must name the offending input value");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertEquals("pending", assetRow(assetId).get("transcribe_status"));
    }

    @Test
    void structuredSummaryBooksItsJsonColumn() throws Exception {
        List<Long> assetIds = harvestAssetIds();
        String card = "## Page\n- Tab management";
        String structure = "{\"schema\":\"vision.prototype-summary/v1\",\"sections\":[]}";

        assertTrue(documentService.applyImageAssetParseResult(
                assetIds.get(0), true, card, structure, null, "vision-summary"));
        String stored = jdbcTemplate.queryForObject(
                "SELECT summary_json::text FROM tp_document_image WHERE id = ?",
                String.class, assetIds.get(0));
        org.junit.jupiter.api.Assertions.assertNotNull(stored, "a structured run must book its structure column");
        assertTrue(stored.contains("prototype-summary"),
                "the booked structure must keep its contract id: " + stored);

        assertTrue(documentService.applyImageAssetParseResult(
                assetIds.get(1), true, card, null, "vision-summary"),
                "a legacy free-text booking stays valid");
        assertNull(jdbcTemplate.queryForObject(
                        "SELECT summary_json::text FROM tp_document_image WHERE id = ?",
                        String.class, assetIds.get(1)),
                "no structure is invented for a free-text booking");
    }

    @Test
    void failureBooksReasonAndStaysRetryable() throws Exception {
        long assetId = harvestAssetIds().get(1);

        assertTrue(documentService.applyImageAssetParseResult(
                assetId, false, null, "两条转录路均未成功——视觉路：ai.vision.model 未配置", null));
        Map<String, Object> failed = assetRow(assetId);
        assertEquals("failed", failed.get("transcribe_status"));
        assertTrue(((String) failed.get("transcribe_error")).contains("ai.vision.model"),
                "the booked reason must carry the actionable key name");

        String card = "## 页面名：订单列表页\n- 导航：侧边栏订单\n- 字段清单：订单号、状态\n"
                + "- 操作：查看详情\n- 校验提示：空态文案";
        assertTrue(documentService.applyImageAssetParseResult(
                assetId, true, card, null, "vision-summary"),
                "a failed asset stays retryable by a later run");
        Map<String, Object> done = assetRow(assetId);
        assertEquals("done", done.get("transcribe_status"));
        assertNull(done.get("transcribe_error"), "booking a summary clears the stale reason");
    }

    @Test
    void ocrTextLayerBooksWithTheSummary() throws Exception {
        List<Long> assetIds = harvestAssetIds();
        String card = "## 页面名：订单页\n- 操作：提交"; // no-cjk-keep: business fixture text under test
        String ocrText = "订单页 | 提交 | 数量 3"; // no-cjk-keep: business fixture text under test

        assertTrue(documentService.applyImageAssetParseResult(
                assetIds.get(0), true, card, null, null, "vision-summary",
                ocrText, "native-ocr-worker", 1, null));

        Map<String, Object> archived = jdbcTemplate.queryForMap(
                "SELECT ocr_text, ocr_engine, ocr_status, ocr_at, ocr_error"
                        + " FROM tp_document_image WHERE id = ?", assetIds.get(0));
        assertEquals(ocrText, archived.get("ocr_text"), "the archived layer must keep its text");
        assertEquals("native-ocr-worker", archived.get("ocr_engine"));
        assertEquals(1, ((Number) archived.get("ocr_status")).intValue());
        org.junit.jupiter.api.Assertions.assertNotNull(archived.get("ocr_at"),
                "an archived layer carries its capture time");
        assertNull(archived.get("ocr_error"));

        assertTrue(documentService.applyImageAssetParseResult(
                assetIds.get(1), true, card, null, null, "vision-summary"),
                "a receipt without the layer still books the summary");
        Map<String, Object> plain = jdbcTemplate.queryForMap(
                "SELECT ocr_text, ocr_status FROM tp_document_image WHERE id = ?", assetIds.get(1));
        assertNull(plain.get("ocr_text"), "no text may be invented when none was collected");
        assertNull(plain.get("ocr_status"), "no archive status when none was collected");
    }

    @Test
    void failedOcrReadBooksStatusAndReasonWhileSummarySucceeds() throws Exception {
        long assetId = harvestAssetIds().get(0);
        String card = "## 页面名：库存页\n- 校验提示：库存不足"; // no-cjk-keep: business fixture text under test

        assertTrue(documentService.applyImageAssetParseResult(
                assetId, true, card, null, null, "vision-summary",
                null, "native-ocr-worker", 3,
                "ocr worker not found: set TP_OCR_WORKER_PATH"));

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT transcribe_status, transcript_summary, ocr_status, ocr_error"
                        + " FROM tp_document_image WHERE id = ?", assetId);
        assertEquals("done", row.get("transcribe_status"),
                "a failed OCR read must not block the summary from booking");
        assertEquals(card, row.get("transcript_summary"));
        assertEquals(3, ((Number) row.get("ocr_status")).intValue());
        assertTrue(((String) row.get("ocr_error")).contains("TP_OCR_WORKER_PATH"),
                "the stored reason must name the actionable key");
    }
}
