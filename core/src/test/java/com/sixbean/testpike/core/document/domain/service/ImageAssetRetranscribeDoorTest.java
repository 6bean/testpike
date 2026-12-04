package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.api.dto.ImageAssetRerunReceipt;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Single-picture rerun door of the picture-text confirmation queue. One click
 * must refresh exactly the picture under review: its row drops back to
 * pending under a fresh generation token, every other picture of the same
 * document keeps its booking and timestamp, and a second click while the
 * first run is still in flight is refused naming the state — never two
 * concurrent runs racing for the same asset. A receipt from a superseded
 * generation is refused, so the newest run always owns the row.
 * Real dev database (chain slot), no mocks; cleanup deletes only rows created
 * here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class ImageAssetRetranscribeDoorTest {

    @Autowired
    private DocumentService documentService;
    @Autowired
    private DocumentImageLinkService documentImageLinkService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private Long createdProjectId;

    /** Uploads a .docx carrying two unique pictures; returns document id + asset ids. */
    private long[] harvester() throws Exception {
        String code = UUID.randomUUID().toString().substring(0, 8);
        createdProjectId = projectService.create(1L,
                new ProjectCreateInput("单图重跑项目" + code, code, "zh-CN", "P1", null));
        byte[] alpha = DocxImageFixture.png(32, 32, 0x102030);
        byte[] beta = DocxImageFixture.png(64, 48, 0x302010);
        DocumentInfo doc = documentService.upload(1L, createdProjectId,
                "原型规格书-单图重跑.docx", DocxImageFixture.checkoutFlow(alpha, beta), null);
        List<Long> assets = jdbcTemplate.queryForList(
                "SELECT id FROM tp_document_image WHERE document_id = ? ORDER BY para_index",
                Long.class, doc.id());
        return new long[]{doc.id(), assets.get(0), assets.get(1)};
    }

    /** Books a finished summary on one asset the way the worker write-back does. */
    private void bookDone(long assetId, String summary) {
        assertTrue(documentService.applyImageAssetParseResult(
                assetId, true, summary, null, "vision-summary"));
    }

    /** Queues one picture against the document's first chunk and returns the link row id. */
    private long queueRow(long documentId, long assetId) {
        long chunkId = jdbcTemplate.queryForObject(
                "SELECT id FROM tp_document_chunk WHERE document_id = ? ORDER BY seq LIMIT 1",
                Long.class, documentId);
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id, channel,"
                        + " confidence, status) VALUES (?, ?, ?, 'semantic', 0.6, 'pending_confirm')"
                        + " RETURNING id",
                Long.class, assetId, chunkId, documentId);
    }

    private Map<String, Object> assetRow(long assetId) {
        return jdbcTemplate.queryForMap(
                "SELECT transcribe_status, transcribe_token, transcript_summary, transcribe_error,"
                        + " to_char(updated_at, 'YYYY-MM-DD HH24:MI:SS.US') AS updated_at_text"
                        + " FROM tp_document_image WHERE id = ?", assetId);
    }

    @AfterEach
    void tearDown() {
        ScratchProjectCleanup.deleteProjectCascade(jdbcTemplate, createdProjectId);
    }

    @Test
    void rerunRefreshesOnlyThatPictureAndRefusesTheSecondClick() throws Exception {
        long[] ids = harvester();
        long documentId = ids[0];
        long target = ids[1];
        long other = ids[2];
        bookDone(target, "## 页面名：旧版结算页"); // no-cjk-keep: business fixture text under test
        bookDone(other, "## 页面名：订单列表页"); // no-cjk-keep: business fixture text under test
        Map<String, Object> otherBefore = assetRow(other);
        long linkId = queueRow(documentId, target);

        ImageAssetRerunReceipt receipt = documentImageLinkService.retranscribe(
                documentId, linkId, 1L);

        assertEquals(target, receipt.imageAssetId());
        assertNotNull(receipt.parseToken(), "the rerun must carry a fresh generation token");
        assertFalse(receipt.parseToken().isBlank());
        Map<String, Object> rerun = assetRow(target);
        assertEquals("pending", rerun.get("transcribe_status"));
        assertEquals(receipt.parseToken(), rerun.get("transcribe_token"));
        assertNull(rerun.get("transcribe_error"), "a rerun clears the previous failure reason");
        Map<String, Object> otherAfter = assetRow(other);
        assertEquals(otherBefore.get("updated_at_text"), otherAfter.get("updated_at_text"),
                "the neighbour row must not be touched by a single-picture rerun");
        assertEquals("done", otherAfter.get("transcribe_status"), "the neighbour stays booked");
        assertEquals(otherBefore.get("transcript_summary"), otherAfter.get("transcript_summary"),
                "the neighbour summary never moves on a single-picture rerun");

        ServiceException second = assertThrows(ServiceException.class,
                () -> documentImageLinkService.retranscribe(documentId, linkId, 1L));
        assertEquals(BizErrorCode.RESOURCE_CONFLICT, second.getCode());
        assertEquals("document.imageLink.rerun_in_flight", second.getMessageKey());
        assertTrue(second.getMessage().contains(String.valueOf(target)),
                "the refusal names the picture it refused: " + second.getMessage());
    }

    @Test
    void staleGenerationReceiptIsRefusedWhileTheRerunOwnsTheRow() throws Exception {
        long[] ids = harvester();
        long documentId = ids[0];
        long target = ids[1];
        bookDone(target, "## 页面名：旧版结算页"); // no-cjk-keep: business fixture text under test
        long linkId = queueRow(documentId, target);
        ImageAssetRerunReceipt receipt = documentImageLinkService.retranscribe(
                documentId, linkId, 1L);

        assertFalse(documentService.applyImageAssetParseResult(
                        target, null, true, "旧代次迟到的摘要", null, null, "vision-summary"),
                "a receipt without the owning token must not overwrite the rerun row");
        assertFalse(documentService.applyImageAssetParseResult(
                        target, "stale-token", true, "旧代次迟到的摘要", null, null, "vision-summary"),
                "a receipt of another generation is refused");

        String fresh = "## 页面名：新版结算页"; // no-cjk-keep: business fixture text under test
        assertTrue(documentService.applyImageAssetParseResult(
                target, receipt.parseToken(), true, fresh, null, null, "vision-summary"));
        Map<String, Object> booked = assetRow(target);
        assertEquals("done", booked.get("transcribe_status"));
        assertEquals(fresh, booked.get("transcript_summary"));
    }

    @Test
    void foreignRowIsRefusedAndAFailedPictureStaysRetryable() throws Exception {
        long[] ids = harvester();
        long documentId = ids[0];
        long target = ids[1];
        long other = ids[2];
        long linkId = queueRow(documentId, target);
        long foreignLinkId = queueRow(documentId, other);

        ServiceException foreign = assertThrows(ServiceException.class,
                () -> documentImageLinkService.retranscribe(documentId + 1L, linkId, 1L));
        assertEquals("document.imageLink.link_foreign_document", foreign.getMessageKey());

        assertTrue(documentService.applyImageAssetParseResult(
                other, false, null, "两条转录路均未成功", null));
        ImageAssetRerunReceipt receipt = documentImageLinkService.retranscribe(
                documentId, foreignLinkId, 1L);
        assertEquals(other, receipt.imageAssetId(),
                "a failed picture can be retried without a repair step");
    }
}
