package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.domain.component.extractor.DocxImageFixture;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import com.sixbean.testpike.common.mq.AiKbIngestMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Producer side of the embedded-picture semantic transcription leg: after a
 * .docx upload has harvested its asset rows, exactly one ai.doc.image-parse
 * message rides out per asset (five-field form carrying the asset id, each
 * with its own fresh generation token as the event anchor), sent after the
 * upload transaction commits through the SAME dispatch synchronizer as the
 * legacy document leg — never a second queue. The asset view door grants a
 * presigned url over the row's stored bytes and refuses fail-closed: a
 * missing row or a missing object names the concrete reason and the operator
 * entry point. Standalone image uploads keep the legacy whole-document
 * message shape (imageAssetId = 0) untouched — byte-zero drift pin.
 * <p>Real dev database (chain slot); the publisher is a spy over the real
 * sender so the dispatch call itself is asserted while the broker send still
 * runs for real. Context + fixture wiring comes from
 * {@link EmbeddedImageParseTestBase} (R40 single source).
 */
class EmbeddedImageAssetDispatchTest extends EmbeddedImageParseTestBase {

    @MockitoSpyBean
    private AiGenPublisher aiGenPublisher;

    private static byte[] tinyPng() {
        byte[] header = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] body = "placeholder-image-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[header.length + body.length];
        System.arraycopy(header, 0, out, 0, header.length);
        System.arraycopy(body, 0, out, header.length, body.length);
        return out;
    }

    private List<Long> assetIdsOf(long documentId) {
        return rig.jdbcTemplate.queryForList(
                "SELECT id FROM tp_document_image WHERE document_id = ? ORDER BY id",
                Long.class, documentId);
    }

    private DocumentInfo uploadDocx(String name) throws Exception {
        long projectId = openProject("资产分发项目");
        byte[] docx = DocxImageFixture.checkoutFlow(
                DocxImageFixture.png(32, 32, 0x204060),
                DocxImageFixture.png(64, 48, 0x604020));
        DocumentInfo doc = rig.documentService.upload(1L, projectId, name, docx, null);
        rig.docId = doc.id();
        return doc;
    }

    @Test
    void docxUploadDispatchesOneSemanticMessagePerHarvestedAsset() throws Exception {
        DocumentInfo doc = uploadDocx("原型规格书分发.docx");
        List<Long> assets = assetIdsOf(doc.id());
        assertEquals(2, assets.size(), "fixture harvests two unique assets");

        ArgumentCaptor<AiDocImageParseMessage> sent =
                ArgumentCaptor.forClass(AiDocImageParseMessage.class);
        org.mockito.Mockito.verify(aiGenPublisher, org.mockito.Mockito.atLeastOnce())
                .publishImageParse(sent.capture());
        List<AiDocImageParseMessage> assetMessages = sent.getAllValues().stream()
                .filter(m -> m.imageAssetId() > 0).toList();
        assertEquals(2, assetMessages.size(),
                "one embedded-picture dispatch message per harvested asset row");

        Set<Long> dispatched = new HashSet<>();
        Set<String> tokens = new HashSet<>();
        for (AiDocImageParseMessage message : assetMessages) {
            dispatched.add(message.imageAssetId());
            assertNotNull(message.parseToken(),
                    "each asset dispatch carries its own fresh event-anchor token");
            assertTrue(message.parseToken().length() >= 16,
                    "event-anchor token is a full generation token");
            assertEquals(doc.id(), message.documentId());
            assertEquals(rig.projectId.longValue(), message.projectId());
            assertEquals(1L, message.operatorId());
            tokens.add(message.parseToken());
        }
        assertEquals(Set.copyOf(assets), dispatched,
                "dispatched asset ids must be exactly the rows the harvest wrote");
        assertEquals(2, tokens.size(), "per-asset tokens must be pairwise distinct");
    }

    @Test
    void assetViewDoorGrantsPresignedUrlOverStoredPictureBytes() throws Exception {
        DocumentInfo doc = uploadDocx("原型规格书查看.docx");
        long assetId = assetIdsOf(doc.id()).get(0);

        String url = rig.documentService.grantImageAssetViewUrl(assetId);

        assertNotNull(url);
        assertTrue(url.contains("documents/" + rig.projectId + "/" + doc.id() + "/images"),
                "presigned url must point at this document's embedded-picture "
                        + "namespace under its stored key, was " + url);
    }

    @Test
    void assetViewDoorRefusesMissingRowNamingIdAndEntry() {
        openProject("资产缺行项目");
        long ghostId = rig.jdbcTemplate.queryForObject(
                "SELECT coalesce(max(id), 0) + 1000 FROM tp_document_image", Long.class);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> rig.documentService.grantImageAssetViewUrl(ghostId),
                "an asset row that never existed must be refused, not served empty");
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains(String.valueOf(ghostId)),
                "refusal must name the requested asset id, was " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("需求提取"),
                "refusal must point at the page where the operator acts, was "
                        + refusal.getMessage());
    }

    @Test
    void assetViewDoorRefusesMissingObjectWithReuploadGuidance() throws Exception {
        DocumentInfo doc = uploadDocx("缺件原型.docx");
        long assetId = assetIdsOf(doc.id()).get(0);
        rig.jdbcTemplate.update(
                "UPDATE tp_document_image SET storage_key = NULL WHERE id = ?", assetId);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> rig.documentService.grantImageAssetViewUrl(assetId),
                "an asset whose bytes never landed must refuse, never serve an empty url");
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("重新上传"),
                "the guidance must name the recovery action (re-upload the source "
                        + "document), was " + refusal.getMessage());
    }

    @Test
    void standaloneImageUploadKeepsLegacyWholeDocumentMessageShape() {
        long projectId = openProject("单图零漂移项目");
        DocumentInfo doc = rig.documentService.upload(1L, projectId,
                "单图零漂移.png", tinyPng(), null);
        rig.docId = doc.id();

        ArgumentCaptor<AiDocImageParseMessage> sent =
                ArgumentCaptor.forClass(AiDocImageParseMessage.class);
        org.mockito.Mockito.verify(aiGenPublisher, org.mockito.Mockito.times(1))
                .publishImageParse(sent.capture());
        AiDocImageParseMessage message = sent.getValue();
        assertEquals(0L, message.imageAssetId(),
                "the standalone image leg keeps imageAssetId = 0 — no asset "
                        + "message may ride a non-docx upload");
        assertEquals(doc.id(), message.documentId());
        assertNotNull(message.parseToken());
    }

    @Test
    void harvestedAssetDocumentPreRegistersChunksThroughSingleKbIngestDoor() throws Exception {
        // Family-B gap pin: the semantic matcher reads the knowledge index,
        // and a fresh document's chapter vectors only existed after the
        // extraction write-back ever published. Transcription routinely wins
        // that race, so the first matching pass is structurally zero. The
        // fix is not a second indexer: the pipeline entry (asset harvest
        // dispatch) must hand the SAME document through the single existing
        // kb-ingest producer so vectors ride in parallel with transcription.
        DocumentInfo doc = uploadDocx("索引前置补登.docx");

        ArgumentCaptor<AiKbIngestMessage> ingests =
                ArgumentCaptor.forClass(AiKbIngestMessage.class);
        org.mockito.Mockito.verify(aiGenPublisher, org.mockito.Mockito.atLeastOnce())
                .publishKbIngest(ingests.capture());
        List<AiKbIngestMessage> mine = ingests.getAllValues().stream()
                .filter(m -> m.documentId() == doc.id()).toList();
        assertEquals(1, mine.size(),
                "entering the picture-text matching pipeline pre-registers the "
                        + "document's own chunk rows exactly once through the "
                        + "single kb-ingest door");
        AiKbIngestMessage message = mine.get(0);
        assertEquals(rig.projectId.longValue(), message.projectId());
        assertEquals(1L, message.operatorId());
        assertEquals(doc.category(), message.category(),
                "the pre-registration rides the document's own category so the "
                        + "knowledge ledger resolves the same source type as "
                        + "the extraction-time publish");
        assertNotNull(message.occurredAt(),
                "occurredAt is part of the consumer dedup grammar — the "
                        + "extraction-time publish must stay a re-ingest, "
                        + "never a swallowed duplicate");
    }

    @Test
    void uploadsWithoutHarvestedAssetsNeverPreRegisterKnowledgeIndex() throws Exception {
        // Byte-zero drift pin on the untouched branches: a text-only upload
        // and a standalone picture upload never gained a knowledge publish at
        // upload time (only the extraction write-back and the DDL_DICT
        // finish did). The pre-registration belongs to the asset pipeline
        // entry alone and must not leak into them.
        long projectId = openProject("补登零漂移项目");
        DocumentInfo markdown = rig.documentService.upload(1L, projectId,
                "纯文本说明.md", "# 章节\n一段测试规格正文".getBytes(StandardCharsets.UTF_8),
                null);
        rig.docId = markdown.id();
        DocumentInfo picture = rig.documentService.upload(1L, projectId,
                "独立图片补登.png", tinyPng(), null);

        org.mockito.Mockito.verify(aiGenPublisher, org.mockito.Mockito.never())
                .publishKbIngest(org.mockito.ArgumentMatchers.argThat(
                        m -> m != null && (m.documentId() == markdown.id()
                                || m.documentId() == picture.id())));
    }
}
