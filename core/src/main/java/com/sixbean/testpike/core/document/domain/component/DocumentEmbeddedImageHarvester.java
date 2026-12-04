package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.common.storage.DocumentFileTypes;
import com.sixbean.testpike.core.document.domain.component.extractor.DocxEmbeddedImageScanner;
import com.sixbean.testpike.core.document.domain.component.extractor.EmbeddedImageAsset;
import com.sixbean.testpike.core.executor.domain.component.ArtifactStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Stores the embedded pictures found in a .docx body flow as asset rows plus
 * object-storage bytes, so the shared single-image transcription channel can
 * pick them up later without ever re-opening the package.
 *
 * <p>Lifecycle pairing (R57): every object written here is removed when the
 * owning document row is deleted — the caller sweeps the row's storage keys
 * before the cascade drops {@code tp_document_image}. Every asset is deduped
 * per document by its content digest, so a picture referenced three times
 * lands exactly one row and one object.
 *
 * <p>Best-effort by contract: a picture that breaks the scan, the size gate or
 * the storage write is skipped with a dev-log line; the surrounding document
 * parse never fails because of the harvest (losing one screenshot must not
 * reject the whole specification).
 */
@Component
public class DocumentEmbeddedImageHarvester {

    private static final Logger log =
            LoggerFactory.getLogger(DocumentEmbeddedImageHarvester.class);

    private final DocxEmbeddedImageScanner scanner;
    private final ArtifactStorage artifactStorage;
    private final JdbcTemplate jdbcTemplate;

    public DocumentEmbeddedImageHarvester(DocxEmbeddedImageScanner scanner,
                                          ArtifactStorage artifactStorage,
                                          JdbcTemplate jdbcTemplate) {
        this.scanner = scanner;
        this.artifactStorage = artifactStorage;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Harvests unique embedded pictures of a freshly parsed .docx.
     *
     * @param projectId  owning project, part of the object key namespace
     * @param documentId owning document row (FK cascade owns the asset rows)
     * @param docxBytes  the exact uploaded package bytes
     * @param imageMaxMb per-image size gate shared with standalone image
     *                   uploads ({@code ai.doc.image.max-mb}); pictures past
     *                   the gate are skipped, never stored
     * @return ids of the asset rows written this harvest (empty on any
     *         swallowed failure); the upload wiring dispatches exactly one
     *         semantic transcription message per returned id, so a folded
     *         duplicate (already-stored digest) never rides a second dispatch
     */
    public List<Long> harvest(long projectId, long documentId, byte[] docxBytes, int imageMaxMb) {
        List<EmbeddedImageAsset> assets;
        try {
            assets = scanner.scan(docxBytes);
        } catch (Exception e) {
            log.warn("embedded picture scan failed for document {}, "
                    + "document parse continues: {}", documentId, e.toString());
            return List.of();
        }
        List<Long> stored = new java.util.ArrayList<>();
        for (EmbeddedImageAsset asset : assets) {
            if (asset.byteSize() > (long) imageMaxMb * 1024 * 1024) {
                log.warn("embedded picture {} ({}, {} bytes) of document {} exceeds "
                                + "ai.doc.image.max-mb={} and is skipped",
                        asset.fileName(), asset.sha256(), asset.byteSize(),
                        documentId, imageMaxMb);
                continue;
            }
            String storageKey = "documents/" + projectId + "/" + documentId
                    + "/images/" + asset.sha256() + "." + asset.mediaType();
            try {
                artifactStorage.putBytes(storageKey, asset.content(),
                        DocumentFileTypes.contentType(asset.mediaType()));
                stored.addAll(insertAssetRow(documentId, asset, storageKey));
            } catch (Exception e) {
                log.warn("embedded picture {} of document {} could not be stored "
                        + "under {}: {}", asset.fileName(), documentId, storageKey,
                        e.toString());
            }
        }
        return stored;
    }

    /** One row per (document, content digest); a repeated reference folds. */
    private List<Long> insertAssetRow(long documentId, EmbeddedImageAsset asset,
                                      String storageKey) {
        // RETURNING over update(): a folded duplicate returns no row, so the
        // caller dispatches only for bytes that actually landed this harvest.
        return jdbcTemplate.queryForList("""
                INSERT INTO tp_document_image (document_id, file_name, media_type,
                        sha256, byte_size, page_no, para_index, anchor_heading,
                        storage_key, transcribe_status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'pending', now(), now())
                ON CONFLICT (document_id, sha256) DO NOTHING
                RETURNING id""",
                Long.class,
                documentId, asset.fileName(), asset.mediaType(), asset.sha256(),
                (long) asset.byteSize(), asset.pageNo(), asset.paraIndex(),
                asset.anchorHeading(), storageKey);
    }
}
