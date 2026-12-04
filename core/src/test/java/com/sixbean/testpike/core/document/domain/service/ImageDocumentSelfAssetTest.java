package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Standalone-picture documents must own an asset row of their own. Prototype
 * screenshots uploaded as single image files were transcribed only onto the
 * document row (chunks), so the picture-matcher, the confirmation queue and
 * the cross-document digest door — which all read tp_document_image — could
 * never see them, and a doc set mixing text files with standalone prototype
 * images silently lost every image from the injection surface. An accepted
 * success write-back of the image-parse door therefore materializes one
 * self-asset row (unique on document + content hash, status done, the
 * structured summary card verbatim); refused or failed write-backs create
 * nothing, and
 * non-image documents never pass this door at all.
 * <p>Real dev database, no mocks. Cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class ImageDocumentSelfAssetTest {

    @Autowired
    private DocumentService documentService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private Long createdProjectId;

    private long createProject() {
        String code = UUID.randomUUID().toString().substring(0, 8);
        createdProjectId = projectService.create(1L,
                new ProjectCreateInput("自资产项目" + code, code, "zh-CN", "P1", null));
        return createdProjectId;
    }

    private static byte[] pngBytes() {
        byte[] header = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] body = ("self-asset-bytes-" + UUID.randomUUID())
                .getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[header.length + body.length];
        System.arraycopy(header, 0, out, 0, header.length);
        System.arraycopy(body, 0, out, header.length, body.length);
        return out;
    }

    private String tokenOf(long docId) {
        return jdbcTemplate.queryForObject(
                "SELECT parse_token FROM tp_document WHERE id = ?", String.class, docId);
    }

    private List<Map<String, Object>> assetRows(long docId) {
        return jdbcTemplate.query(
                "SELECT file_name, media_type, sha256, byte_size, storage_key,"
                        + " transcribe_status, transcript_summary, transcribe_route,"
                        + " page_no, para_index, anchor_heading"
                        + " FROM tp_document_image WHERE document_id = ?",
                new org.springframework.jdbc.core.ColumnMapRowMapper(), docId);
    }

    @AfterEach
    void tearDown() {
        // tp_document_image carries ON DELETE CASCADE from tp_document, so
        // deleting the documents folds the asset rows away with them.
        ScratchProjectCleanup.deleteProjectCascade(jdbcTemplate, createdProjectId);
    }

    @Test
    void acceptedSuccessWriteBackMaterializesSelfAssetRow() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "登录页原型.png", pngBytes(), null);
        String hash = jdbcTemplate.queryForObject(
                "SELECT file_hash FROM tp_document WHERE id = ?", String.class, doc.id());
        String card = "# 登录页\n\n导航：首页/登录\n\n字段：用户名、密码、验证码\n\n操作：登录\n\n校验：密码至少 8 位";

        boolean applied = documentService.applyImageParseResult(
                doc.id(), tokenOf(doc.id()), true, card, null, "vision-transcribe");
        assertTrue(applied, "fresh-token success write-back must be accepted");

        List<Map<String, Object>> rows = assetRows(doc.id());
        assertEquals(1, rows.size(),
                "an accepted picture transcription must book exactly one self-asset row");
        Map<String, Object> a = rows.get(0);
        assertEquals(hash, a.get("sha256"),
                "the self-asset hash is the document's own content hash");
        assertEquals("png", a.get("media_type"));
        assertEquals("登录页原型", a.get("file_name"),
                "the queue/digest display name is the document name");
        assertEquals("done", a.get("transcribe_status"));
        assertEquals(card, String.valueOf(a.get("transcript_summary")));
        assertEquals("vision-transcribe", a.get("transcribe_route"));
        assertNull(a.get("page_no"), "a self asset has no body-flow anchor");
        assertNull(a.get("para_index"));
        assertNull(a.get("anchor_heading"));
    }

    @Test
    void reparseSuccessFoldsIntoTheSameAssetRow() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "报表页原型.png", pngBytes(), null);
        documentService.applyImageParseResult(doc.id(), tokenOf(doc.id()), true,
                "# 旧卡\n\n字段：旧的", null, "vision-transcribe");

        // Rotate the generation the way a fresh run starts: row back at
        // parsing, new token, chunk slate reset (the product's supported
        // routes — reparse-from-failed and delete-reupload — never carry old
        // chunks here; this fixture resets them for the same reason). The
        // (document, sha256) unique key must fold, not stack.
        jdbcTemplate.update("DELETE FROM tp_document_chunk WHERE document_id = ?", doc.id());
        jdbcTemplate.update("UPDATE tp_document SET status = 0 WHERE id = ?", doc.id());
        String fresh = "rotated-" + UUID.randomUUID();
        jdbcTemplate.update("UPDATE tp_document SET parse_token = ? WHERE id = ?", fresh, doc.id());
        assertTrue(documentService.applyImageParseResult(
                doc.id(), fresh, true, "# 新卡\n\n字段：新的", null, "ocr-transcribe"));

        List<Map<String, Object>> rows = assetRows(doc.id());
        assertEquals(1, rows.size(), "a re-parse of the same bytes folds into one asset row");
        assertEquals("done", rows.get(0).get("transcribe_status"));
        assertTrue(String.valueOf(rows.get(0).get("transcript_summary")).contains("新卡"),
                "the latest booked card wins");
    }

    @Test
    void refusedAndFailedWriteBacksCreateNoAssetRow() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "被拒原型.png", pngBytes(), null);

        // Superseded generation: refused, nothing lands anywhere.
        jdbcTemplate.update("UPDATE tp_document SET parse_token = ? WHERE id = ?",
                "rotated-" + UUID.randomUUID(), doc.id());
        assertTrue(!documentService.applyImageParseResult(
                doc.id(), "dead-token", true, "# 旧代\n\n内容", null, "vision-transcribe"));

        // Honest failure write-back with the live token: the document row
        // carries the failure; no asset row is invented for it.
        assertTrue(documentService.applyImageParseResult(
                doc.id(), tokenOf(doc.id()), false, null, "图片模糊无法转录，请重新上传原图"));

        assertEquals(0, assetRows(doc.id()).size(),
                "only an accepted success may materialize a self-asset row");
    }

    @Test
    void textDocumentParsePathStaysUntouched() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "说明.md",
                ("# 说明\n\n纯文本文档，不经图片写回门。" + UUID.randomUUID())
                        .getBytes(StandardCharsets.UTF_8), null);
        assertEquals(1, ((Number) jdbcTemplate.queryForObject(
                "SELECT status FROM tp_document WHERE id = ?", Integer.class, doc.id()))
                .intValue(), "text upload keeps its synchronous success path");
        assertEquals(0, assetRows(doc.id()).size(),
                "non-image documents must never grow a self-asset row");
    }
}
