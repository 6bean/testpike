package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.domain.component.extractor.DocxImageFixture;
import com.sixbean.testpike.core.executor.domain.component.ArtifactStorage;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Upload-parse wiring of the embedded-picture harvest: uploading a .docx that
 * carries prototype screenshots must land one tp_document_image row per unique
 * picture with its body-flow anchors, and the raw bytes must sit in object
 * storage under the row's storage_key so the shared single-image transcription
 * channel can consume them unchanged. Oversize pictures fold through the same
 * per-image size gate as standalone uploads (skipped, never stored) and the
 * document itself still succeeds — losing one 11MB photo must not reject the
 * whole specification. pdf/md/plain-image upload paths gain no asset rows at
 * all (byte-zero drift pins).
 * <p>Real dev database (chain slot), no mocks; cleanup deletes only rows here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class DocumentEmbeddedImageHarvestTest {

    @Autowired
    private DocumentService documentService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @Autowired
    private ArtifactStorage artifactStorage;

    private Long createdProjectId;

    private long createProject() {
        String code = UUID.randomUUID().toString().substring(0, 8);
        createdProjectId = projectService.create(1L,
                new ProjectCreateInput("内嵌图采集项目" + code, code, "zh-CN", "P1", null));
        return createdProjectId;
    }

    private List<Map<String, Object>> assetRows(long documentId) {
        return jdbcTemplate.queryForList(
                "SELECT file_name, media_type, sha256, byte_size, page_no, para_index,"
                        + " anchor_heading, storage_key, transcribe_status"
                        + " FROM tp_document_image WHERE document_id = ? ORDER BY para_index",
                documentId);
    }

    @AfterEach
    void tearDown() {
        // Asset rows ride the FK cascade; their storage objects are left on
        // disk exactly like the sibling image-parse tests do after uploads,
        // so the window stays read-only against shared buckets.
        ScratchProjectCleanup.deleteProjectCascade(jdbcTemplate, createdProjectId);
    }

    @Test
    void docxUploadPersistsUniqueAssetsWithAnchorsAndReadableStorage() throws Exception {
        long projectId = createProject();
        byte[] alpha = DocxImageFixture.png(32, 32, 0x204060);
        byte[] beta = DocxImageFixture.png(64, 48, 0x604020);
        byte[] docx = DocxImageFixture.checkoutFlow(alpha, beta);

        DocumentInfo doc = documentService.upload(1L, projectId, "原型规格书.docx", docx, null);
        assertEquals(1, ((Number) jdbcTemplate.queryForObject(
                "SELECT status FROM tp_document WHERE id = ?", Integer.class, doc.id())).intValue(),
                "the text path must still succeed when pictures are harvested");

        List<Map<String, Object>> rows = assetRows(doc.id());
        assertEquals(2, rows.size(), "three picture references fold to two unique assets");

        Map<String, Object> first = rows.get(0);
        assertEquals("proto-login.png", first.get("file_name"));
        assertEquals("png", first.get("media_type"));
        assertEquals(DocxImageFixture.sha256(alpha), first.get("sha256"));
        assertEquals((long) alpha.length, ((Number) first.get("byte_size")).longValue());
        assertEquals(1, ((Number) first.get("page_no")).intValue());
        assertEquals("Checkout flow", first.get("anchor_heading"));
        assertNotNull(first.get("para_index"));
        assertEquals("pending", first.get("transcribe_status"));

        Map<String, Object> second = rows.get(1);
        assertEquals(DocxImageFixture.sha256(beta), second.get("sha256"));
        assertEquals(2, ((Number) second.get("page_no")).intValue());

        // The transcription channel reads these bytes verbatim later: prove the
        // stored object round-trips to the exact original picture bytes.
        String storageKey = (String) first.get("storage_key");
        assertNotNull(storageKey, "the asset must carry its object-storage key");
        assertTrue(artifactStorage.exists(storageKey));
        assertEquals(alpha.length, artifactStorage.readBytesQuietly(storageKey).length);
        assertEquals(DocxImageFixture.sha256(artifactStorage.readBytesQuietly(storageKey)),
                first.get("sha256"), "stored bytes must hash to the recorded digest");
    }

    @Test
    void oversizeEmbeddedPictureIsSkippedDocumentStillSucceeds() throws Exception {
        long projectId = createProject();
        byte[] small = DocxImageFixture.png(32, 32, 0x112233);
        // 11MB of pseudo-random bytes as a "PNG": past the shipped 10MB
        // per-image gate, still inside the 50MB document gate.
        byte[] oversize = new byte[11 * 1024 * 1024];
        for (int i = 0; i < oversize.length; i++) {
            oversize[i] = (byte) (i * 31 + (i >>> 8) * 7 + 13);
        }
        byte[] docx = DocxImageFixture.checkoutFlow(small, oversize);

        DocumentInfo doc = documentService.upload(1L, projectId, "大图规格书.docx", docx, null);
        assertEquals(1, ((Number) jdbcTemplate.queryForObject(
                "SELECT status FROM tp_document WHERE id = ?", Integer.class, doc.id())).intValue(),
                "an oversize picture must never reject the whole document");

        List<Map<String, Object>> rows = assetRows(doc.id());
        assertEquals(1, rows.size(), "only the in-limit picture is kept");
        assertEquals(DocxImageFixture.sha256(small), rows.get(0).get("sha256"));
    }

    @Test
    void markdownAndStandaloneImageUploadsProduceNoAssetRows() {
        long projectId = createProject();
        byte[] markdown = ("# 支付规则\n\n" + "会员下单后需在 30 分钟内完成支付，超时自动释放库存。\n"
                .repeat(4)).getBytes(StandardCharsets.UTF_8);
        DocumentInfo md = documentService.upload(1L, projectId, "规则说明.md", markdown, null);
        assertEquals(1, ((Number) jdbcTemplate.queryForObject(
                "SELECT status FROM tp_document WHERE id = ?", Integer.class, md.id())).intValue());
        assertTrue(assetRows(md.id()).isEmpty(), "markdown carries no embedded pictures");

        byte[] header = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] body = "standalone-image-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] pngFile = new byte[header.length + body.length];
        System.arraycopy(header, 0, pngFile, 0, header.length);
        System.arraycopy(body, 0, pngFile, header.length, body.length);
        DocumentInfo img = documentService.upload(1L, projectId, "界面截图.png", pngFile, null);
        // The image branch returns before any docx scan: it stays an async
        // transcription row, never an asset row of its own.
        assertTrue(assetRows(img.id()).isEmpty(),
                "a standalone image document is not an embedded-picture asset");
    }
}
