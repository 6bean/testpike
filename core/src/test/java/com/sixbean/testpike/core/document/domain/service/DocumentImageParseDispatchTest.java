package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Image-document async transcription state machine (first segment of the image
 * parse chain): an image upload must NOT parse synchronously inside the
 * request — the row lands at status 0 (parsing) carrying a fresh generation
 * token, and the internal parse-result door mutates the row only while the
 * row is still at status 0 with the same token. Three states are asserted:
 * success write-back (chunks land, status 1), honest failure write-back
 * (status 2 with the reason), and superseded/stale write-back (row already
 * terminal or rotated token = the write-back is refused and changes nothing).
 * <p>Real dev database, no mocks. Cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class DocumentImageParseDispatchTest {

    @Autowired
    private DocumentService documentService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    /**
     * Spy over the REAL publisher: the dispatch call itself is asserted here,
     * while the live send still runs against the real broker (no stubbed
     * transport). Broker landing is re-proven end-to-end with the consumer
     * segment's L4 window.
     */
    @MockitoSpyBean
    private AiGenPublisher aiGenPublisher;

    private Long createdProjectId;

    private long createProject() {
        createdProjectId = ScratchProjectCleanup.createScratchProject(projectService, "图片转录项目");
        return createdProjectId;
    }

    private static byte[] pngBytes() {
        // Real PNG signature followed by payload — enough for the magic gate.
        byte[] header = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] body = "placeholder-image-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[header.length + body.length];
        System.arraycopy(header, 0, out, 0, header.length);
        System.arraycopy(body, 0, out, header.length, body.length);
        return out;
    }

    private Map<String, Object> row(long id) {
        return jdbcTemplate.queryForMap(
                "SELECT status, parse_token, error_msg, chunk_count, transcribe_route"
                        + " FROM tp_document WHERE id = ?",
                id);
    }

    @AfterEach
    void tearDown() {
        ScratchProjectCleanup.deleteProjectCascade(jdbcTemplate, createdProjectId);
    }

    @Test
    void imageUploadLandsParsingWithFreshTokenNoSyncChunks() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "界面截图.png", pngBytes(), null);

        Map<String, Object> r = row(doc.id());
        assertEquals(0, ((Number) r.get("status")).intValue(),
                "image upload must stay at status 0 (async transcription), not sync-parse");
        assertNotNull(r.get("parse_token"), "generation token must be minted at upload");
        assertEquals(0, ((Number) r.get("chunk_count")).intValue());
        Integer chunks = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_chunk WHERE document_id = ?",
                Integer.class, doc.id());
        assertEquals(0, chunks == null ? 0 : chunks, "no chunks before the transcription lands");
    }

    @Test
    void successWriteBackLandsChunksAndTerminalState() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "表格截图.png", pngBytes(), null);
        String token = (String) row(doc.id()).get("parse_token");

        String transcribed = "# 转录标题\n\n| 名称 | 数量 |\n|---|---|\n| 甲 | 1 |\n\n正文说明若干。";
        boolean applied = documentService.applyImageParseResult(
                doc.id(), token, true, transcribed, null);
        assertTrue(applied, "matching-token write-back must be accepted");

        Map<String, Object> r = row(doc.id());
        assertEquals(1, ((Number) r.get("status")).intValue());
        assertTrue(((Number) r.get("chunk_count")).intValue() >= 1);
        Integer chunks = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_chunk WHERE document_id = ?",
                Integer.class, doc.id());
        assertTrue(chunks != null && chunks >= 1, "transcribed markdown must enter the chunk chain");
    }

    @Test
    void failureWriteBackMarksFailedWithReason() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "小图.png", pngBytes(), null);
        String token = (String) row(doc.id()).get("parse_token");

        boolean applied = documentService.applyImageParseResult(
                doc.id(), token, false, null, "图太小无法转录，请传原图后在「需求提取」页重新上传");
        assertTrue(applied);

        Map<String, Object> r = row(doc.id());
        assertEquals(2, ((Number) r.get("status")).intValue());
        assertNotNull(r.get("error_msg"));
        assertTrue(String.valueOf(r.get("error_msg")).contains("图太小"));
    }

    @Test
    void staleGenerationAndTerminalRowWritesAreRefused() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "旧代截图.png", pngBytes(), null);
        String oldToken = (String) row(doc.id()).get("parse_token");

        // Rotate the generation (what a re-submit does): the old token must die.
        jdbcTemplate.update(
                "UPDATE tp_document SET parse_token = ? WHERE id = ?",
                "rotated-" + UUID.randomUUID(), doc.id());
        boolean staleRefused = !documentService.applyImageParseResult(
                doc.id(), oldToken, true, "# 旧代结果\n正文", null);
        assertTrue(staleRefused, "write-back with a superseded token must be refused");
        assertEquals(0, ((Number) row(doc.id()).get("status")).intValue(),
                "refused write-back must leave the row untouched");

        // Terminal row: even the current token must not re-open a finished row.
        String liveToken = (String) row(doc.id()).get("parse_token");
        assertTrue(documentService.applyImageParseResult(
                doc.id(), liveToken, true, "# 有效转录\n\n内容正文。", null));
        assertFalse(documentService.applyImageParseResult(
                        doc.id(), liveToken, true, "# 重复回执\n\n再来一次。", null),
                "a terminal document must ignore duplicate write-backs of its own token");
    }

    @Test
    void imageUploadDispatchesParseMessageCarryingTheGenerationToken() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "派单截图.png", pngBytes(), null);
        String token = (String) row(doc.id()).get("parse_token");

        ArgumentCaptor<AiDocImageParseMessage> captor =
                ArgumentCaptor.forClass(AiDocImageParseMessage.class);
        verify(aiGenPublisher).publishImageParse(captor.capture());
        AiDocImageParseMessage sent = captor.getValue();
        assertEquals(doc.id(), sent.documentId());
        assertEquals(projectId, sent.projectId());
        assertEquals(1L, sent.operatorId());
        assertEquals(token, sent.parseToken(),
                "the dispatch must carry the row's current generation token so the "
                        + "write-back door can reject superseded runs");
    }

    @Test
    void nonImageUploadNeverDispatchesImageParse() {
        long projectId = createProject();
        documentService.upload(1L, projectId, "需求说明.md",
                "# 标题\n\n正文内容。".getBytes(StandardCharsets.UTF_8), null);
        verify(aiGenPublisher, never()).publishImageParse(any());
    }

    @Test
    void imageUploadPersistsOriginalKeyAndGrantsViewUrl() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "查看原图.png", pngBytes(), null);

        String storageKey = jdbcTemplate.queryForObject(
                "SELECT storage_key FROM tp_document WHERE id = ?", String.class, doc.id());
        assertNotNull(storageKey,
                "an image row must persist its original object key at upload — the async "
                        + "worker reads the bytes through the view door, a NULL key there "
                        + "means every transcription dies as missing-original");
        String url = documentService.grantImageOriginalViewUrl(doc.id());
        assertNotNull(url);
        assertTrue(url.contains("documents/" + projectId + "/" + doc.id()),
                "presigned url must point at this row's stored original, was " + url);
    }

    @Test
    void nonImageDocumentViewGrantRefusesNamingTypeAndEntry() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "接口说明.md",
                "# 标题\n\n正文内容。".getBytes(StandardCharsets.UTF_8), null);

        com.sixbean.testpike.common.exception.ServiceException refusal = assertThrows(
                com.sixbean.testpike.common.exception.ServiceException.class,
                () -> documentService.grantImageOriginalViewUrl(doc.id()),
                "the original view door is image-family only — a text row must be refused");
        assertTrue(refusal.getMessage().contains("markdown"),
                "refusal must name the row's actual file type (canonical resolve value), "
                        + "was " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("需求提取"),
                "refusal must point at the page where the operator acts, was "
                        + refusal.getMessage());
    }

    @Test
    void missingStoredOriginalViewGrantRefusesWithReuploadGuidance() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "缺件图.png", pngBytes(), null);
        jdbcTemplate.update("UPDATE tp_document SET storage_key = NULL WHERE id = ?", doc.id());

        com.sixbean.testpike.common.exception.ServiceException refusal = assertThrows(
                com.sixbean.testpike.common.exception.ServiceException.class,
                () -> documentService.grantImageOriginalViewUrl(doc.id()));
        assertTrue(refusal.getMessage().contains("重新上传"),
                "a row whose original object is gone must be told to re-upload, was "
                        + refusal.getMessage());
    }

    // ---- re-submit door: a failed image row re-enters parsing with a
    // fresh generation token, so the dead run's write-back stays refused ----

    @Test
    void reparseOfFailedImageClaimsFreshGenerationAndRedispatches() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "重解析图.png", pngBytes(), null);
        String firstToken = (String) row(doc.id()).get("parse_token");
        assertTrue(documentService.applyImageParseResult(
                doc.id(), firstToken, false, null, "转录服务不可用，请稍后重新解析"));

        documentService.requestImageReparse(doc.id());

        Map<String, Object> r = row(doc.id());
        assertEquals(0, ((Number) r.get("status")).intValue(),
                "re-submit must land the failed row back at parsing (status 0)");
        String secondToken = (String) r.get("parse_token");
        assertNotNull(secondToken);
        assertFalse(secondToken.equals(firstToken),
                "re-submit must rotate the generation token");
        assertTrue(r.get("error_msg") == null || String.valueOf(r.get("error_msg")).isBlank(),
                "re-submit must clear the stale failure text");
        org.mockito.ArgumentCaptor<com.sixbean.testpike.common.mq.AiDocImageParseMessage> sent =
                org.mockito.ArgumentCaptor.forClass(
                        com.sixbean.testpike.common.mq.AiDocImageParseMessage.class);
        verify(aiGenPublisher, times(2)).publishImageParse(sent.capture());
        assertEquals(secondToken, sent.getAllValues().get(1).parseToken(),
                "the redispatched message must carry the fresh generation token");

        // The superseded generation can never write back over the new run.
        assertFalse(documentService.applyImageParseResult(
                        doc.id(), firstToken, true, "# 旧代回写\\n正文", null),
                "old-generation write-back must stay refused after the rotation");
    }

    @Test
    void reparseRefusesInFlightAndNonImageRows_namingTheRealState() {
        long projectId = createProject();
        DocumentInfo parsing = documentService.upload(1L, projectId, "在途图.png", pngBytes(), null);

        com.sixbean.testpike.common.exception.ServiceException inFlight = assertThrows(
                com.sixbean.testpike.common.exception.ServiceException.class,
                () -> documentService.requestImageReparse(parsing.id()));
        assertTrue(inFlight.getMessage().contains("解析中"),
                "an in-flight row must be told the parse is still running, was "
                        + inFlight.getMessage());

        DocumentInfo md = documentService.upload(1L, projectId, "说明.md",
                "# 标题\n\n正文内容。".getBytes(StandardCharsets.UTF_8), null);
        com.sixbean.testpike.common.exception.ServiceException nonImage = assertThrows(
                com.sixbean.testpike.common.exception.ServiceException.class,
                () -> documentService.requestImageReparse(md.id()));
        assertTrue(nonImage.getMessage().contains("图片"),
                "a text document must be told re-parse is image-only, was "
                        + nonImage.getMessage());
    }

    // ---- transcription provenance ledger (image-document chain honesty face) ----

    @Test
    void transcribeRouteLandsOnSuccessWriteBackAndClearsOnReparse() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "网格截图.png", pngBytes(), null);
        String token = (String) row(doc.id()).get("parse_token");

        assertTrue(documentService.applyImageParseResult(
                doc.id(), token, true,
                "# 转录表\n\n| 列 | 值 |\n|---|---|\n| 甲 | 1 |\n\n正文。",
                null, "ocr-transcribe"));
        assertEquals("ocr-transcribe", row(doc.id()).get("transcribe_route"),
                "an accepted write-back must book the transcription leg that made the chunks");

        // Walk the real re-submit door: a rotated generation carries no
        // provenance until its own write-back lands.
        jdbcTemplate.update("UPDATE tp_document SET status = 2 WHERE id = ?", doc.id());
        documentService.requestImageReparse(doc.id());
        assertEquals(null, row(doc.id()).get("transcribe_route"),
                "generation rotation must clear the stale route booking");
    }

    @Test
    void unknownSourceTypeIsRefusedAndLeavesRowUntouched() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "来源存疑.png", pngBytes(), null);
        String token = (String) row(doc.id()).get("parse_token");

        com.sixbean.testpike.common.exception.ServiceException refusal = assertThrows(
                com.sixbean.testpike.common.exception.ServiceException.class,
                () -> documentService.applyImageParseResult(
                        doc.id(), token, true, "# 任意正文\n内容。", null, "telepathy-scan"),
                "an off-list source type must be refused at the door");
        assertTrue(refusal.getMessage().contains("telepathy-scan"),
                "the refusal must name the offending input value, was " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("ocr-transcribe"),
                "the refusal must show the allowed value set, was " + refusal.getMessage());

        Map<String, Object> r = row(doc.id());
        assertEquals(0, ((Number) r.get("status")).intValue(),
                "a refused write-back must leave the row at parsing");
        assertEquals(null, r.get("transcribe_route"));
        assertEquals(0, ((Number) r.get("chunk_count")).intValue(),
                "a refused write-back must not land chunks");
    }

    /**
     * Rejection branch 1 of the bad-image trio: a receipt arriving without
     * any generation token cannot be reconciled against the in-flight run,
     * so the door refuses it naming the re-submit entry the operator can
     * actually follow (guidance must be walkable, not a bare error).
     */
    @Test
    void writeBackWithoutGenerationTokenIsRefusedNamingTheResubmitDoor() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "无令牌图.png", pngBytes(), null);

        for (String token : new String[] {null, "   "}) {
            com.sixbean.testpike.common.exception.ServiceException refusal = assertThrows(
                    com.sixbean.testpike.common.exception.ServiceException.class,
                    () -> documentService.applyImageParseResult(
                            doc.id(), token, true, "# 任意正文\\n内容。", null, "ocr-transcribe"),
                    "a receipt without a generation token must be refused at the door");
            assertTrue(refusal.getMessage().contains("分代"),
                    "the refusal must name the missing token as the cause, was "
                            + refusal.getMessage());
            assertTrue(refusal.getMessage().contains("文档管理")
                            && refusal.getMessage().contains("重新解析"),
                    "the refusal must point at the page and the action that recovers, "
                            + "was " + refusal.getMessage());
        }

        Map<String, Object> r = row(doc.id());
        assertEquals(0, ((Number) r.get("status")).intValue(),
                "a refused write-back must leave the row at parsing");
        assertEquals(0, ((Number) r.get("chunk_count")).intValue());
        assertEquals(null, r.get("transcribe_route"),
                "a refused write-back must not book any provenance");
    }

    /**
     * Rejection branch 2: an accepted-but-empty transcription must never be
     * settled as success with zero chunks (the historical false-accept bug).
     * The door takes ownership of the receipt, flips the row to failed and
     * states the reason plus the resubmit entry; nothing is booked as parsed.
     */
    @Test
    void emptyTranscriptionSettlesAsFailedAndNeverBooksSuccess() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "空转录图.png", pngBytes(), null);
        String token = (String) row(doc.id()).get("parse_token");

        boolean settled = documentService.applyImageParseResult(
                doc.id(), token, true, "   ", null, "vision-transcribe");
        assertTrue(settled, "the receipt of a live generation is consumed, not retried forever");

        Map<String, Object> r = row(doc.id());
        assertEquals(2, ((Number) r.get("status")).intValue(),
                "an empty transcription must settle as failed, never as success");
        assertEquals(0, ((Number) r.get("chunk_count")).intValue(),
                "an empty transcription must not fake a chunk count");
        Integer chunks = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_chunk WHERE document_id = ?",
                Integer.class, doc.id());
        assertEquals(0, chunks == null ? 0 : chunks,
                "an empty transcription must not land chunk rows");
        String msg = String.valueOf(r.get("error_msg"));
        assertTrue(msg.contains("转录结果为空"),
                "the failure text must state the empty result as the cause, was " + msg);
        assertTrue(msg.contains("需求提取") && msg.contains("重新提交"),
                "the failure text must name the page and action the operator can follow, "
                        + "was " + msg);
        assertEquals(null, r.get("transcribe_route"),
                "a write-back that landed nothing must not book transcription provenance");
    }

    /**
     * Rejection branch 3: the same empty-transcription path on a superseded
     * generation is refused entirely — a dead run may not even flip the row
     * to failed while a newer parse is in flight.
     */
    @Test
    void emptyTranscriptionOnSupersededGenerationLeavesRowUntouched() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "旧代空图.png", pngBytes(), null);
        String oldToken = (String) row(doc.id()).get("parse_token");
        jdbcTemplate.update("UPDATE tp_document SET parse_token = ? WHERE id = ?",
                "rotated-" + UUID.randomUUID(), doc.id());

        boolean settled = documentService.applyImageParseResult(
                doc.id(), oldToken, true, "", null, "ocr-transcribe");
        assertFalse(settled, "an empty receipt from a dead generation must be refused");

        Map<String, Object> r = row(doc.id());
        assertEquals(0, ((Number) r.get("status")).intValue(),
                "the refused write-back must leave the row untouched at parsing");
        assertEquals(null, r.get("error_msg"),
                "a refused write-back must not overwrite the live run's row with failure text");
    }
}
