package com.sixbean.testpike.core.document.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiKbIngestMessage;
import com.sixbean.testpike.core.audit.domain.component.Audit;
import com.sixbean.testpike.core.audit.domain.component.AuditLogContext;
import com.sixbean.testpike.core.audit.domain.component.AuditSnapshot;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.common.domain.component.SortColumnPolicy;
import com.sixbean.testpike.core.document.api.dto.DocumentDeletionImpact;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.knowledge.domain.component.KnowledgeLedgerCleanupSupport;
import com.sixbean.testpike.core.requirement.domain.service.RequirementService;
import com.sixbean.testpike.core.document.domain.component.ChunkPiece;
import com.sixbean.testpike.common.storage.DocumentFileTypes;
import com.sixbean.testpike.core.document.domain.component.DocumentFormatMagic;
import com.sixbean.testpike.core.document.domain.component.DocumentImageParseDispatchSync;
import com.sixbean.testpike.core.document.domain.component.DocumentKbIngestDispatchSync;
import com.sixbean.testpike.core.document.domain.component.DocumentUploadedEvent;
import com.sixbean.testpike.core.document.domain.component.ExtractionSourceId;
import com.sixbean.testpike.core.document.domain.component.MarkdownChunkSplitter;
import com.sixbean.testpike.core.document.domain.component.extractor.DocumentTextExtractors;
import com.sixbean.testpike.core.document.domain.service.DocSetService;
import com.sixbean.testpike.core.document.domain.service.DocumentService;
import com.sixbean.testpike.core.events.domain.component.AiTaskEventTrimSweeper;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.executor.domain.component.ArtifactStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import com.sixbean.testpike.common.util.Sha256Hex;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;


@Service
public class DocumentServiceImpl implements DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentServiceImpl.class);

    
    public static final String MAX_SIZE_MB_KEY = "ai.doc.max-size-mb";
    
    private static final int DEFAULT_MAX_SIZE_MB = 50;

    /** segment B: preceding-neighbour text budget key (hot-updatable). */
    static final String CHUNK_CONTEXT_CHARS_KEY = "ai.doc.chunk-context-chars";
    /** Factory value of the context budget (V605 seed keeps this in step). */
    static final int DEFAULT_CHUNK_CONTEXT_CHARS = 4000;

    /**
 * Document categories (tp_document.doc_category value set). REFERENCE marks
 * pure-knowledge uploads: accepted at upload, started outside the
 * requirement-extraction queue; its per-document usage switches stay
 * marks the source doc requirement points and cases are derived from --
 * same extraction door as TEST_SPEC, never tightened.
 */
    public static final String CATEGORY_TEST_SPEC = "TEST_SPEC";
    public static final String CATEGORY_REQUIREMENT_DOC = "REQUIREMENT_DOC";
    public static final String CATEGORY_DDL_DICT = "DDL_DICT";
    public static final String CATEGORY_REFERENCE = "REFERENCE";
    private static final java.util.Set<String> CATEGORIES =
            java.util.Set.of(CATEGORY_TEST_SPEC, CATEGORY_REQUIREMENT_DOC,
                    CATEGORY_DDL_DICT, CATEGORY_REFERENCE);

    /**
     * Hot-update whitelist of categories whose uploads default the per-document
     * "participate in requirement extraction" switch ON (V415 seed). Shipped
     * default is an equivalence fold-in of the historical gate: ON for
     * TEST_SPEC/REQUIREMENT_DOC/DDL_DICT, OFF for REFERENCE -- adopting the
     * whitelist may never tighten what participates today (decision 9 guard).
     */
    public static final String EXTRACTION_ALLOW_CATEGORIES_KEY =
            "ai.doc.extraction-allow-categories";
    private static final String DEFAULT_EXTRACTION_ALLOW_CATEGORIES =
            CATEGORY_TEST_SPEC + "," + CATEGORY_REQUIREMENT_DOC + "," + CATEGORY_DDL_DICT;

    /** Hot-updatable per-image upload size gate for the transcription chain. */
    public static final String IMAGE_MAX_MB_KEY = "ai.doc.image.max-mb";
    /** Scanned-PDF raster route keys (hot-reload, factory defaults seeded in V687). */
    public static final String SCANNED_RASTER_ENABLED_KEY = "ai.doc.scanned-pdf-raster.enabled";
    public static final String PDF_TEXTLESS_RATIO_KEY = "ai.doc.pdf.textless-ratio";
    public static final String PDF_RASTER_MAX_PAGES_KEY = "ai.doc.pdf.raster-max-pages";
    static final double DEFAULT_PDF_TEXTLESS_RATIO = 0.05;
    static final int DEFAULT_PDF_RASTER_MAX_PAGES = 100;
    private static final int DEFAULT_IMAGE_MAX_MB = 10;

    private static final int STATUS_PARSING = 0;
    private static final int STATUS_SUCCESS = 1;
    private static final int STATUS_FAILED = 2;

    
    private static final String DOCUMENT_COLUMNS = """
            SELECT id, project_id, name, file_type, file_hash, size_bytes, storage_key,
                   status, chunk_count, error_msg, doc_category,
                   use_for_extraction, use_in_case_prompt, use_in_grounding, revision,
                   lineage_group_id,
                   CASE WHEN lineage_group_id IS NULL THEN NULL ELSE
                        (SELECT count(*) FROM tp_document v
                          WHERE v.lineage_group_id = tp_document.lineage_group_id
                            AND v.id <= tp_document.id) END AS lineage_seq,
                   CASE WHEN lineage_group_id IS NULL THEN NULL ELSE
                        (SELECT count(*) FROM tp_document v
                          WHERE v.lineage_group_id = tp_document.lineage_group_id) END AS lineage_size,
                   transcribe_route, set_id
            FROM tp_document
            """;
    private static final RowMapper<DocumentInfo> MAPPER = (rs, rowNum) -> new DocumentInfo(
            rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
            rs.getLong(6), rs.getString(7), rs.getInt(8), rs.getInt(9), rs.getString(10),
            rs.getString(11), rs.getBoolean(12), rs.getBoolean(13), rs.getBoolean(14),
            rs.getInt(15), rs.getObject(16, Long.class),
            ordinalOrNull(rs, 17), ordinalOrNull(rs, 18), rs.getString(19),
            rs.getObject(20, Long.class));

    /**
     * Read a nullable BIGINT aggregate as Integer. Postgres counts arrive as int8,
     * so {@code getObject(col, Integer.class)} rejects the conversion; narrow the
     * value explicitly and keep the NULL branch for rows outside a lineage group.
     */
    private static Integer ordinalOrNull(ResultSet rs, int column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : (int) value;
    }


    private final JdbcTemplate jdbcTemplate;
    private final ArtifactStorage artifactStorage;
    private final SystemConfigReader systemConfigReader;
    private final com.sixbean.testpike.core.document.domain.component
            .DocumentEmbeddedImageHarvester embeddedImageHarvester;
    private final MarkdownChunkSplitter chunkSplitter;
    private final AiGenPublisher aiGenPublisher;
    private final ApplicationEventPublisher eventPublisher;
    private final AiTaskEventTrimSweeper eventTrimSweeper;
    private final com.sixbean.testpike.core.linkage.domain.service.ObjectChangedEventPublisher
            objectChangedEvents;
    private final com.sixbean.testpike.core.config.domain.service.ConfigService configService;
    private final DocumentTextExtractors documentTextExtractors;
    private final com.sixbean.testpike.core.document.domain.component.extractor
            .ScannedPdfRoutingPolicy scannedPdfRoutingPolicy;
    private final com.sixbean.testpike.core.document.domain.component.extractor
            .PdfPageCountProbe pdfPageCountProbe;
    private final DocSetService docSetService;
    /** Delete-path hook: a removed object finalizes its pending impact rows at once. */
    private final com.sixbean.testpike.core.linkage.domain.component.LinkageImpactOrphanSweeper
            linkageImpactSweeper;
    /** Optional derived-asset deletion on the document delete door. */
    private final RequirementService requirementService;
    private final CaseService caseService;
    /** Knowledge copies derived from a deleted document always leave with it. */
    private final KnowledgeLedgerCleanupSupport knowledgeLedgerCleanup;

    public DocumentServiceImpl(JdbcTemplate jdbcTemplate,
                              ArtifactStorage artifactStorage,
                              SystemConfigReader systemConfigReader,
                              MarkdownChunkSplitter chunkSplitter,
                              AiGenPublisher aiGenPublisher,
                              ApplicationEventPublisher eventPublisher,
                              AiTaskEventTrimSweeper eventTrimSweeper,
                              com.sixbean.testpike.core.linkage.domain.service.ObjectChangedEventPublisher
                                      objectChangedEvents,
                              com.sixbean.testpike.core.config.domain.service.ConfigService configService,
                              DocumentTextExtractors documentTextExtractors,
                              com.sixbean.testpike.core.document.domain.component
                                      .DocumentEmbeddedImageHarvester embeddedImageHarvester,
                              com.sixbean.testpike.core.document.domain.component.extractor
                                      .ScannedPdfRoutingPolicy scannedPdfRoutingPolicy,
                              com.sixbean.testpike.core.document.domain.component.extractor
                                      .PdfPageCountProbe pdfPageCountProbe,
                              DocSetService docSetService,
                              com.sixbean.testpike.core.linkage.domain.component.LinkageImpactOrphanSweeper
                                      linkageImpactSweeper,
                              @org.springframework.context.annotation.Lazy
                              RequirementService requirementService,
                              @org.springframework.context.annotation.Lazy
                              CaseService caseService,
                              KnowledgeLedgerCleanupSupport knowledgeLedgerCleanup) {
        this.jdbcTemplate = jdbcTemplate;
        this.artifactStorage = artifactStorage;
        this.systemConfigReader = systemConfigReader;
        this.embeddedImageHarvester = embeddedImageHarvester;
        this.chunkSplitter = chunkSplitter;
        this.aiGenPublisher = aiGenPublisher;
        this.eventPublisher = eventPublisher;
        this.eventTrimSweeper = eventTrimSweeper;
        this.objectChangedEvents = objectChangedEvents;
        this.configService = configService;
        this.documentTextExtractors = documentTextExtractors;
        this.scannedPdfRoutingPolicy = scannedPdfRoutingPolicy;
        this.pdfPageCountProbe = pdfPageCountProbe;
        this.docSetService = docSetService;
        this.linkageImpactSweeper = linkageImpactSweeper;
        this.requirementService = requirementService;
        this.caseService = caseService;
        this.knowledgeLedgerCleanup = knowledgeLedgerCleanup;
    }

    @Override
    @Audit(objectType = "document", action = "doc_upload", objectId = "#result.id", after = "#result")
    public DocumentInfo upload(long operatorId, long projectId, String filename, byte[] content,
                               String category) {
        return upload(operatorId, projectId, filename, content, category, null);
    }

    @Override
    @Audit(objectType = "document", action = "doc_upload", objectId = "#result.id", after = "#result")
    public DocumentInfo upload(long operatorId, long projectId, String filename, byte[] content,
                               String category, Long setId) {
        assertProjectExists(projectId);
        // Single upload gate shared by the admin, internal and MCP facades:
        // an owned set id passes through, a foreign or unknown one is refused
        // naming both sides before any row exists (R40 one source, no second
        // check per facade). null setId routes into the project default set.
        Long gatedSetId = docSetService.requireSetForUpload(projectId, setId);
        String fileType = DocumentFileTypes.resolve(filename);
        String docCategory = resolveCategory(category);
        assertSizeAllowed(content == null ? 0 : content.length);
        byte[] bytes = content == null ? new byte[0] : content;
        DocumentFormatMagic.assertPackageMatches(fileType, bytes, filename);
        boolean imageDoc = DocumentFileTypes.isImage(fileType);
        if (imageDoc) {
            assertImageSizeAllowed(bytes.length);
        }
        String fileHash = sha256Hex(bytes);
        String displayName = DocumentFileTypes.stripExtension(filename);
        Long lineageGroupId = findLineageGroupId(projectId, displayName, fileType);
        assertNotDuplicatedInGroup(fileHash, filename, lineageGroupId);

        String parseToken = imageDoc
                ? java.util.UUID.randomUUID().toString().replace("-", "")
                : null;
        Long docId = insertPlaceholder(projectId, displayName, fileType, fileHash,
                bytes.length, operatorId, docCategory, lineageGroupId, parseToken, gatedSetId);
        if (lineageGroupId == null) {
            // First member of a fresh lineage group: the row roots its own group.
            jdbcTemplate.update("UPDATE tp_document SET lineage_group_id = ? WHERE id = ?",
                    docId, docId);
        }
        String storageKey = "documents/" + projectId + "/" + docId
                + DocumentFileTypes.storageSuffix(fileType);
        try {
            artifactStorage.putBytes(storageKey, bytes,
                    DocumentFileTypes.contentType(fileType));
            if (imageDoc) {
                // Persist the object key NOW (the terminal markSuccess/markFailed
                // writes only run on the synchronous parse path): the async
                // worker fetches the bytes through the original-view door, and
                // a NULL key at dispatch time would make every transcription
                // die as missing-original.
                jdbcTemplate.update("UPDATE tp_document SET storage_key = ?, "
                        + "updated_at = now() WHERE id = ?", storageKey, docId);
                // Image rows wait for the async transcription write-back on the
                // internal parse-result door — no model call inside the request
                // (minute-level transcription would violate the response budget).
                // The ai.doc.image-parse dispatch runs after this transaction
                // commits (named synchronization, same precedent as the
                // quick-review auto-approve sync): a rolled-back upload must
                // never strand a message, and a broker outage must never fail
                // the upload itself — the row degrades to status 0 and the
                // stall sweeper re-dispatches.
                com.sixbean.testpike.common.mq.AiDocImageParseMessage dispatch =
                        new com.sixbean.testpike.common.mq.AiDocImageParseMessage(
                                docId, projectId, operatorId, parseToken);
                DocumentImageParseDispatchSync sync =
                        new DocumentImageParseDispatchSync(aiGenPublisher, dispatch);
                if (org.springframework.transaction.support
                        .TransactionSynchronizationManager.isSynchronizationActive()) {
                    org.springframework.transaction.support
                            .TransactionSynchronizationManager.registerSynchronization(sync);
                } else {
                    sync.afterCommit();
                }
                return load(docId);
            }
            String text = extractText(fileType, bytes);
            // Scanned-PDF route, judged right after extractText by text
            // density (per the batch ruling — an image-based PDF must not be
            // rejected inside the upload request while the route is on). A
            // real text layer, or the route switched off, keeps the legacy
            // synchronous behaviour byte-for-byte.
            if (com.sixbean.testpike.common.storage.DocumentFileTypes.TYPE_PDF
                    .equals(fileType)) {
                com.sixbean.testpike.core.document.domain.component.extractor
                        .ScannedPdfRoutingPolicy.Outcome scanned =
                        decideScannedPdf(text, bytes);
                if (scanned.decision() == com.sixbean.testpike.core.document.domain
                        .component.extractor.ScannedPdfRoutingPolicy.Decision.ROUTE_RASTER) {
                    return dispatchRasterTranscription(docId, projectId, operatorId, storageKey);
                }
                if (scanned.decision() == com.sixbean.testpike.core.document.domain
                        .component.extractor.ScannedPdfRoutingPolicy.Decision.REJECT_OVER_LIMIT) {
                    throw new ServiceException("图片版 PDF 共 " + scanned.pageCount()
                            + " 页，超过单次栅格转录上限 " + rasterMaxPages()
                            + "（ai.doc.pdf.raster-max-pages，可在「系统设置」调整上限后重新上传）",
                            BizErrorCode.VALIDATION_ERROR).withMessageKey("document.upload.raster_pdf_exceeds_limit", scanned.pageCount(), rasterMaxPages());
                }
            }
            List<ChunkPiece> pieces = chunkSplitter.split(text);
            if (pieces.isEmpty()) {
                throw new ServiceException("未能从文档中解析出有效内容（可能为图片版 PDF 或空文件），"
                        + "建议改用含文字层的 PDF / Markdown 后，在「需求提取」页点「上传文档」重新上传",
                        BizErrorCode.VALIDATION_ERROR).withMessageKey("document.upload.no_parseable_content");
            }
            insertChunks(docId, pieces);
            DocumentInfo uploaded = markSuccess(docId, storageKey, pieces.size(),
                    projectId, operatorId, docCategory);
            if (DocumentFileTypes.TYPE_DOCX.equals(fileType)) {
                // Embedded prototype screenshots ride the parse that already has
                // the package bytes in hand. The harvest is best-effort and can
                // never fail the document; parts past the shared
                // ai.doc.image.max-mb gate are skipped, not rejected.
                List<Long> harvestedAssets = embeddedImageHarvester.harvest(projectId, docId,
                        bytes, systemConfigReader.getInt(IMAGE_MAX_MB_KEY,
                                DEFAULT_IMAGE_MAX_MB));
                dispatchAssetTranscription(docId, projectId, operatorId, harvestedAssets,
                        docCategory);
            }
            if (lineageGroupId != null) {
                // Re-upload into a known lineage: pair against the group's newest
                // parsed version automatically — no manual reanalyze step.
                eventPublisher.publishEvent(new DocumentUploadedEvent(
                        uploaded.id(), projectId, operatorId, lineageGroupId));
            }
            // Linkage bus announcement: a committed parse-success upload is the
            // document's change fact. The publisher defers to afterCommit (a
            // rollback emits nothing) and never blocks the main flow. The doc
            // member has no field-level diff at upload time, so changedFields
            // stays null = arm every edge registered for doc in the ledger;
            // objectVersion is the count of parsed members this row roots or
            // joins in its lineage group (a real post-write version anchor,
            // not a fabricated constant).
            Integer lineageVersion = jdbcVersionOfLineage(projectId, uploaded.id());
            objectChangedEvents.publish(
                    new com.sixbean.testpike.core.linkage.api.dto.ObjectChangedEventMessage(
                            com.sixbean.testpike.core.linkage.api.dto.ObjectChangedEventType
                                    .DOC.name(),
                            uploaded.id(), projectId, operatorId, lineageVersion,
                            null, System.currentTimeMillis()));
            return uploaded;
        } catch (Exception e) {
            String reason = e instanceof ServiceException ? e.getMessage()
                    : "文档解析失败，请检查文件内容或格式";
            log.warn("F1 document parsing failed: docId={} file={} err={}", docId, filename, e.toString());
            return markFailed(docId, storageKey, reason);
        }
    }

    @Override
    @Transactional
    public boolean applyImageAssetParseResult(long assetId, String parseToken, boolean success,
                                              String summary, String summaryJson,
                                              String errorMsg, String sourceType) {
        return applyImageAssetParseResult(assetId, parseToken, success, summary, summaryJson,
                errorMsg, sourceType, null, null, null, null);
    }

    @Override
    @Transactional
    public boolean applyImageAssetParseResult(long assetId, String parseToken, boolean success,
                                              String summary, String summaryJson,
                                              String errorMsg, String sourceType,
                                              String ocrText, String ocrEngine,
                                              Integer ocrStatus, String ocrError) {
        // Provenance honesty for the asset channel: only the two semantic legs
        // may be booked. An off-list value is refused naming the input; no row moves.
        if (sourceType != null
                && !java.util.Set.of("vision-summary", "ocr-derived").contains(sourceType)) {
            throw new ServiceException("内嵌图转录回执的素材来源值不合规: " + sourceType
                    + "；请改为下列之一 — vision-summary / ocr-derived"
                    + "（示例 sourceType=vision-summary），留空表示非机器转录",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.embedded.receipt_source_invalid", sourceType);
        }
        if (!success) {
            String reason = (errorMsg == null || errorMsg.isBlank())
                    ? "内嵌图转录失败，可在「需求提取」页重新上传源文档重新采集该图" : errorMsg;
            String capped = reason.length() > 480 ? reason.substring(0, 480) : reason;
            return jdbcTemplate.update("UPDATE tp_document_image SET transcribe_status = 'failed',"
                            + " transcribe_error = ?, updated_at = now()"
                            + " WHERE id = ? AND transcribe_status <> 'done'"
                            + " AND (transcribe_token IS NULL OR transcribe_token = ?)",
                    capped, assetId, parseToken) > 0;
        }
        if (summary == null || summary.isBlank()) {
            // Same honesty rule as the document door: an empty success would
            // fake a completed transcription, so the row lands at failed.
            return jdbcTemplate.update("UPDATE tp_document_image SET transcribe_status = 'failed',"
                            + " transcribe_error = ?, updated_at = now()"
                            + " WHERE id = ? AND transcribe_status <> 'done'"
                            + " AND (transcribe_token IS NULL OR transcribe_token = ?)",
                    "内嵌图转录结果为空，未写入摘要；重新上传源文档可再次触发该图转录", assetId, parseToken) > 0; // no-cjk-keep: user-facing refusal text, locale key below
        }
        return jdbcTemplate.update("UPDATE tp_document_image SET transcribe_status = 'done',"
                        + " transcript_summary = ?, summary_json = CAST(? AS jsonb),"
                        + " transcribe_error = NULL,"
                        + " transcribe_route = ?,"
                        + " ocr_text = ?, ocr_engine = ?, ocr_status = ?, ocr_error = ?,"
                        + " ocr_at = CASE WHEN CAST(? AS SMALLINT) IS NULL THEN NULL ELSE now() END,"
                        + " updated_at = now()"
                        + " WHERE id = ? AND transcribe_status <> 'done'"
                        + " AND (transcribe_token IS NULL OR transcribe_token = ?)",
                summary, summaryJson, sourceType,
                ocrText, ocrEngine, ocrStatus,
                ocrError == null || ocrError.isBlank() ? null
                        : (ocrError.length() > 460 ? ocrError.substring(0, 460) : ocrError),
                ocrStatus, assetId, parseToken) > 0;
    }

    @Override
    @Transactional
    public boolean applyImageParseResult(long documentId, String parseToken, boolean success,
                                         String markdown, String errorMsg, String sourceType) {
        if (parseToken == null || parseToken.isBlank()) {
            throw new ServiceException("转录回执缺少分代 token，无法核对在途代次；"
                    + "请到「文档管理」列表对该行点「重新解析」重新发起",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.transcribe.receipt_token_missing");
        }
        // Provenance honesty: only the three CHECK-pinned transcription legs may
        // be booked. An off-list value is refused naming the input; no row moves.
        if (sourceType != null
                && !java.util.Set.of("vision-transcribe", "ocr-transcribe", "raster-pdf")
                        .contains(sourceType)) {
            throw new ServiceException("转录回执的素材来源值不合规: " + sourceType
                    + "；请改为下列之一 — vision-transcribe / ocr-transcribe / raster-pdf"
                    + "（示例 sourceType=ocr-transcribe），留空表示非机器转录",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.image.receipt_source_invalid", sourceType);
        }
        if (!success) {
            String reason = (errorMsg == null || errorMsg.isBlank())
                    ? "图片转录失败，请在「需求提取」列表对该行重新提交" : errorMsg;
            String capped = reason.length() > 480 ? reason.substring(0, 480) : reason;
            return jdbcTemplate.update("UPDATE tp_document SET status = ?, error_msg = ?,"
                            + " updated_at = now() WHERE id = ? AND status = ? AND parse_token = ?",
                    STATUS_FAILED, capped, documentId, STATUS_PARSING, parseToken) > 0;
        }
        java.util.List<ChunkPiece> pieces = chunkSplitter.split(
                markdown == null ? "" : markdown);
        if (pieces.isEmpty()) {
            // Same generation gate as every other write: settle the row only
            // when it is still at parsing WITH THIS token, and report the
            // truth — an accepted-but-no-op receipt would hide a superseded
            // generation from the worker.
            int settled = jdbcTemplate.update("UPDATE tp_document SET status = ?, error_msg = ?,"
                            + " updated_at = now() WHERE id = ? AND status = ? AND parse_token = ?",
                    STATUS_FAILED,
                    "转录结果为空，未入库任何内容；请在「需求提取」列表重新提交该图片",
                    documentId, STATUS_PARSING, parseToken);
            return settled > 0;
        }
        // The accepted claim books which leg produced the chunks now backing
        // this row; a null sourceType records no provenance.
        int claimed = jdbcTemplate.update("UPDATE tp_document SET status = ?, chunk_count = ?,"
                        + " error_msg = NULL, transcribe_route = ?, updated_at = now()"
                        + " WHERE id = ? AND status = ? AND parse_token = ?",
                STATUS_SUCCESS, pieces.size(), sourceType, documentId, STATUS_PARSING, parseToken);
        if (claimed == 0) {
            // Terminal row or superseded generation: refuse, change nothing.
            return false;
        }
        insertChunks(documentId, pieces);
        materializeSelfAsset(documentId, markdown, sourceType);
        return true;
    }

    /**
     * Book the standalone-picture document's own asset row. Before this step
     * an image uploaded as a single file existed only as document row plus
     * chunks, so every consumer that reads tp_document_image — the text-image
     * matcher, the confirmation queue and the cross-document digest door —
     * was blind to it, and a doc set mixing text files with standalone
     * prototype images silently lost all of them from the injection surface.
     * This is a write-side materialization, not a second channel: the row
     * carries the same unique key (document + content hash), the same
     * structured summary-card shape and status vocabulary the embedded
     * harvester uses, so downstream matching/queue/digest stay unchanged
     * (one shared channel, never a second one).
     * A re-parse of the same bytes folds into the one row and the latest
     * booked card wins; body-flow anchors stay NULL because a self asset has
     * no position inside another document's flow.
     */
    private void materializeSelfAsset(long documentId, String summary, String sourceType) {
        Map<String, Object> doc = jdbcTemplate.queryForMap(
                "SELECT name, file_type, file_hash, size_bytes, storage_key"
                        + " FROM tp_document WHERE id = ?", documentId);
        jdbcTemplate.update("""
                INSERT INTO tp_document_image (document_id, file_name, media_type,
                        sha256, byte_size, page_no, para_index, anchor_heading,
                        storage_key, transcribe_status, transcript_summary,
                        transcribe_error, transcribe_route, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, NULL, NULL, NULL, ?, 'done', ?, NULL, ?, now(), now())
                ON CONFLICT (document_id, sha256) DO UPDATE SET
                        file_name = EXCLUDED.file_name,
                        storage_key = EXCLUDED.storage_key,
                        transcribe_status = 'done',
                        transcript_summary = EXCLUDED.transcript_summary,
                        transcribe_error = NULL,
                        transcribe_route = EXCLUDED.transcribe_route,
                        updated_at = now()
                """,
                documentId, doc.get("name"), doc.get("file_type"),
                doc.get("file_hash"), doc.get("size_bytes"), doc.get("storage_key"),
                summary, sourceType);
    }

    @Override
    @Transactional
    public DocumentInfo requestImageReparse(long documentId) {
        java.util.Map<String, Object> current;
        try {
            current = jdbcTemplate.queryForMap("SELECT project_id, created_by, file_type, status, "
                    + "parse_token FROM tp_document WHERE id = ?", documentId);
        } catch (org.springframework.dao.EmptyResultDataAccessException gone) {
            throw new ServiceException("文档不存在（可能已被删除），请到「文档管理」列表核对该文档后重新操作",
                    BizErrorCode.NOT_FOUND).withMessageKey("document.lookup.not_found");
        }
        if (!DocumentFileTypes.isImage((String) current.get("file_type"))) {
            throw new ServiceException("该文档是文本类文件（" + current.get("file_type")
                    + "），没有图片转录环节；需要重新提取请在「需求提取」页点「提取」",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.transcribe.text_file_unsupported", current.get("file_type"));
        }
        int status = ((Number) current.get("status")).intValue();
        if (status == STATUS_PARSING) {
            throw new ServiceException("该图片正在解析中，请等待本轮完成；"
                    + "超过时限会自动置为「解析失败」，可在「文档管理」对该行点「重新解析」", BizErrorCode.RESOURCE_CONFLICT).withMessageKey("document.transcribe.image_in_progress");
        }
        if (status != STATUS_FAILED) {
            throw new ServiceException("该图片已解析完成，无需重新解析；"
                    + "如需重跑请删除文档后在「需求提取」页重新上传", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.transcribe.image_already_done");
        }
        String freshToken = java.util.UUID.randomUUID().toString().replace("-", "");
        // Conditional claim: only a row still at failed with the SAME observed
        // generation may be rotated — a concurrent write-back that settled the
        // row first makes this a no-op and the caller sees the honest refusal.
        // Generation rotation clears the previous leg's booking: the fresh run
        // carries its own provenance when its write-back lands.
        int claimed = jdbcTemplate.update("UPDATE tp_document SET status = ?, parse_token = ?,"
                        + " error_msg = NULL, transcribe_route = NULL, updated_at = now()"
                        + " WHERE id = ? AND status = ? AND parse_token = ?",
                STATUS_PARSING, freshToken, documentId, STATUS_FAILED, current.get("parse_token"));
        if (claimed == 0) {
            throw new ServiceException("文档状态刚发生变化（另一轮回写可能刚刚完成），请到「文档管理」列表核对该行最新状态后再操作",
                    BizErrorCode.RESOURCE_CONFLICT).withMessageKey("document.transition.state_changed");
        }
        com.sixbean.testpike.common.mq.AiDocImageParseMessage dispatch =
                new com.sixbean.testpike.common.mq.AiDocImageParseMessage(documentId,
                        ((Number) current.get("project_id")).longValue(),
                        ((Number) current.get("created_by")).longValue(), freshToken);
        DocumentImageParseDispatchSync sync =
                new DocumentImageParseDispatchSync(aiGenPublisher, dispatch);
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(sync);
        } else {
            sync.afterCommit();
        }
        return load(documentId);
    }

    @Override
    public String grantImageOriginalViewUrl(long documentId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT name, file_type, storage_key FROM tp_document WHERE id = ?", documentId);
        if (rows.isEmpty()) {
            throw new ServiceException("文档 " + documentId + " 不存在，可能已被删除；"
                    + "请在「需求提取」页刷新列表确认", BizErrorCode.NOT_FOUND).withMessageKey("document.lookup.doc_not_found", documentId);
        }
        Map<String, Object> row = rows.get(0);
        String fileType = String.valueOf(row.get("file_type"));
        // The transcription channel serves both shapes today: image-family
        // originals (verbatim leg) and scanned PDFs (raster leg). Other
        // types still refuse naming the accepted sets.
        if (!DocumentFileTypes.isImage(fileType)
                && !DocumentFileTypes.TYPE_PDF.equals(fileType)) {
            throw new ServiceException("文档《" + row.get("name") + "》的文件类型是 " + fileType
                    + "，既不是图片族（png/jpg/jpeg/webp/gif/bmp）也不是 PDF，"
                    + "原件查看口仅受理这两类转录素材；"
                    + "文字类文档可在「需求提取」页展开该行走分块预览查看原文",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.view.original_type_unsupported", row.get("name"), fileType);
        }
        Object storedKey = row.get("storage_key");
        String objectKey = storedKey == null ? null : String.valueOf(storedKey);
        if (objectKey == null || objectKey.isBlank() || !artifactStorage.exists(objectKey)) {
            throw new ServiceException("文档《" + row.get("name") + "》的原件在对象存储中不存在"
                    + "（上传字节可能未落盘或已被清理），无法转录；请在「需求提取」页删除该行后"
                    + "重新上传原图", BizErrorCode.NOT_FOUND).withMessageKey("document.view.original_object_missing", row.get("name"));
        }
        return artifactStorage.grantViewUrl(objectKey);
    }

    /**
     * Defers one semantic-transcription dispatch per harvested asset past the
     * upload transaction, riding the SAME image-parse queue as the legacy
     * document leg (one queue, two legs — never a second pipeline). Each
     * message carries its own fresh generation token as the event anchor so
     * the ai-call ledger can pair run and receipt per picture; the asset
     * write-back door is guarded by the row's own terminal status.
     * <p>Entering this pipeline also opens the knowledge-index lane early:
     * the semantic matcher searches indexed chunk vectors, and a picture's
     * transcription routinely lands before the extraction write-back ever
     * publishes the ingest — leaving the first matching pass structurally
     * empty. The document's own chunk rows therefore ride the single
     * existing kb-ingest producer at pipeline entry (the chunk rows commit
     * with this same upload transaction, the consumer rebuilds its vectors
     * by delete-then-add, so the later extraction-time publish stays a safe
     * re-ingest rather than a swallowed duplicate — never a second indexer,
     * R40). Text-only and standalone-picture uploads never reach this seam,
     * so their existing publish posture stays byte-zero.
     */
    private void dispatchAssetTranscription(long docId, long projectId, long operatorId,
                                           List<Long> assetIds, String category) {
        if (assetIds == null || assetIds.isEmpty()) {
            return;
        }
        for (Long assetId : assetIds) {
            String assetToken = java.util.UUID.randomUUID().toString().replace("-", "");
            com.sixbean.testpike.common.mq.AiDocImageParseMessage dispatch =
                    new com.sixbean.testpike.common.mq.AiDocImageParseMessage(
                            docId, projectId, operatorId, assetToken, assetId);
            DocumentImageParseDispatchSync sync =
                    new DocumentImageParseDispatchSync(aiGenPublisher, dispatch);
            if (org.springframework.transaction.support
                    .TransactionSynchronizationManager.isSynchronizationActive()) {
                org.springframework.transaction.support
                        .TransactionSynchronizationManager.registerSynchronization(sync);
            } else {
                sync.afterCommit();
            }
        }
        com.sixbean.testpike.common.mq.AiKbIngestMessage ingest =
                new com.sixbean.testpike.common.mq.AiKbIngestMessage(
                        docId, projectId, operatorId, System.currentTimeMillis(), category);
        DocumentKbIngestDispatchSync ingestSync =
                new DocumentKbIngestDispatchSync(aiGenPublisher, ingest);
        if (org.springframework.transaction.support
                .TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support
                    .TransactionSynchronizationManager.registerSynchronization(ingestSync);
        } else {
            ingestSync.afterCommit();
        }
    }

    @Override
    public String grantImageAssetViewUrl(long assetId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT file_name, storage_key FROM tp_document_image WHERE id = ?", assetId);
        if (rows.isEmpty()) {
            throw new ServiceException("内嵌图资产 " + assetId + " 不存在（源文档可能已删除，"
                    + "或该图尚未随解析入库）；请在「需求提取」页刷新该文档的内嵌图列表确认",
                    BizErrorCode.NOT_FOUND).withMessageKey("document.embedded.asset_missing", assetId);
        }
        Map<String, Object> row = rows.get(0);
        Object storedKey = row.get("storage_key");
        String objectKey = storedKey == null ? null : String.valueOf(storedKey);
        if (objectKey == null || objectKey.isBlank() || !artifactStorage.exists(objectKey)) {
            throw new ServiceException("内嵌图《" + row.get("file_name")
                    + "》的原件在对象存储中不存在（上传字节可能未落盘或已被清理），无法转录；"
                    + "请在「需求提取」页删除该源文档后重新上传，采集会重新入库该图",
                    BizErrorCode.NOT_FOUND).withMessageKey("document.embedded.original_object_missing", row.get("file_name"));
        }
        return artifactStorage.grantViewUrl(objectKey);
    }

    /**
     * Post-write version anchor for the doc bus announcement: how many parsed
     * members the lineage of this document now holds (the row roots its own
     * lineage on a first upload). Read over the same connection that just
     * wrote the success status, so it reflects the committed shape.
     */
    private Integer jdbcVersionOfLineage(long projectId, long docId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document "
                        + "WHERE lineage_group_id = (SELECT lineage_group_id FROM tp_document WHERE id = ?) "
                        + "AND status = ?",
                Integer.class, docId, STATUS_SUCCESS);
        return count == null ? 1 : count;
    }

    @Override
    public DocumentInfo get(long id) {
        return jdbcTemplate.query(DOCUMENT_COLUMNS + " WHERE id = ?", MAPPER, id)
                .stream().findFirst()
                .orElseThrow(() -> new ServiceException("文档不存在（或已删除）"
                        + "，请点「刷新」回到「需求提取」列表重新选择", BizErrorCode.NOT_FOUND));
    }

    @Override
    public PageResult<DocumentInfo> list(long projectId, Integer status, String keyword,
                                         int page, int size) {
        return list(projectId, status, keyword, null, page, size, null, null);
    }

    /**
 * Sort whitelist for the document list . Values are physical
 * columns of tp_document; the map output is the only thing reaching the
 * ORDER BY clause, enforced fail-closed by the shared sort-column gate.
 * created_at stays out of the whitelist: the page renders no time column, so
 * exposing it would widen the contract without a consumer.
 */
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "id", "id",
            "name", "name",
            "file_type", "file_type",
            "size_bytes", "size_bytes",
            "chunk_count", "chunk_count",
            "doc_category", "doc_category",
            "status", "status",
            "file_hash", "file_hash");

    /**
     * ORDER BY builder for the document window: a null/blank key keeps the
     * historical id DESC default; a whitelisted key orders by that column with
     * the id DESC tie-break pinned; an off-list key is refused fail-closed.
     */
    private String orderClause(String sortBy, String sortDir) {
        String column = SortColumnPolicy.require(sortBy, SORT_COLUMNS, "Document");
        if (column == null) {
            return " ORDER BY id DESC";
        }
        return " ORDER BY " + column
                + ("asc".equalsIgnoreCase(sortDir) ? " ASC" : " DESC")
                + ", id DESC";
    }

    @Override
    public PageResult<DocumentInfo> list(long projectId, Integer status, String keyword, String category,
                                         int page, int size, String sortBy, String sortDir) {
        return list(projectId, status, keyword, category, null, page, size, sortBy, sortDir);
    }

    @Override
    public PageResult<DocumentInfo> list(long projectId, Integer status, String keyword, String category,
                                         Long setId, int page, int size, String sortBy, String sortDir) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(200, Math.max(1, size == 0 ? 20 : size));
        StringBuilder where = new StringBuilder(" WHERE project_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(projectId);
        if (status != null) {
            where.append(" AND status = ?");
            args.add(status);
        }
        if (category != null && !category.isBlank()) {
            where.append(" AND doc_category = ?");
            args.add(category.trim().toUpperCase());
        }
        if (setId != null) {
            where.append(" AND set_id = ?");
            args.add(setId);
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND name ILIKE ?");
            args.add("%" + keyword.trim() + "%");
        }
        Long total = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document" + where, Long.class, args.toArray());
        args.add(safeSize);
        args.add((safePage - 1) * safeSize);
        List<DocumentInfo> list = jdbcTemplate.query(
                DOCUMENT_COLUMNS + where + orderClause(sortBy, sortDir) + " LIMIT ? OFFSET ?",
                MAPPER, args.toArray());
        return new PageResult<>(list, total == null ? 0L : total);
    }

    @Override
    public DocumentDeletionImpact deletionImpact(long id) {
        DocumentInfo current = requireDocument(id);
        long projectId = current.projectId();
        List<Long> derivedRequirementIds = documentDerivedRequirementIds(projectId, id);
        List<Long> derivedCaseIds = derivedRequirementIds.isEmpty()
                ? List.of() : casesLinkedToRequirements(derivedRequirementIds);
        long knowledgeCount = knowledgeLedgerCleanup.countDocumentLedgers(projectId, id);
        return new DocumentDeletionImpact(derivedRequirementIds.size(), derivedCaseIds.size(), knowledgeCount);
    }

    @Override
    @Transactional
    @Audit(objectType = "document", action = "doc_delete", objectId = "#id")
    public void delete(long operatorId, long id) {
        deleteInternal(operatorId, id, false, false);
    }

    @Override
    @Transactional
    @Audit(objectType = "document", action = "doc_delete", objectId = "#id")
    public void delete(long operatorId, long id, boolean deleteRequirements, boolean deleteCases) {
        deleteInternal(operatorId, id, deleteRequirements, deleteCases);
    }

    private void deleteInternal(long operatorId, long id, boolean deleteRequirements, boolean deleteCases) {
        DocumentInfo current = requireDocument(id);
        long projectId = current.projectId();
        AuditLogContext.setBefore(AuditSnapshot.snapshot(current));
        String storageKey = current.storageKey();
        // Harvested embedded-picture objects leave with the document row: the
        // FK cascade drops tp_document_image but never touches object storage,
        // so sweep the recorded keys first (R57 create/delete pairing).
        for (String assetKey : jdbcTemplate.queryForList(
                "SELECT storage_key FROM tp_document_image "
                        + "WHERE document_id = ? AND storage_key IS NOT NULL",
                String.class, id)) {
            artifactStorage.deleteQuietly(assetKey);
        }
        // Caller-chosen derived assets leave first (child rows before their
        // parents). Cases and requirement points go through their own standard
        // doors so snapshots, audit rows and retirement events stay single-
        // sourced. The knowledge copies derived from the deleted items leave in
        // the same transaction: none of them can outlive the source row.
        List<Long> derivedRequirementIds = documentDerivedRequirementIds(projectId, id);
        List<Long> derivedCaseIds = derivedRequirementIds.isEmpty()
                ? List.of() : casesLinkedToRequirements(derivedRequirementIds);
        if (deleteCases && !derivedCaseIds.isEmpty()) {
            for (Long caseId : derivedCaseIds) {
                caseService.delete(operatorId, caseId);
            }
            deleteCaseRequirementLinks("case_id", derivedCaseIds);
            knowledgeLedgerCleanup.purgeCases(projectId, derivedCaseIds);
        }
        if (deleteRequirements && !derivedRequirementIds.isEmpty()) {
            // Unlink whatever cases stay behind so the requirement delete door
            // (which refuses linked requirement points) can run.
            deleteCaseRequirementLinks("requirement_id", derivedRequirementIds);
            for (Long requirementId : derivedRequirementIds) {
                requirementService.delete(operatorId, requirementId);
            }
            knowledgeLedgerCleanup.purgeRequirements(projectId, derivedRequirementIds);
        }
        // The knowledge copies derived from the document itself always leave
        // with it: the ledger rows and their vector chunks are pure retrieval
        // copies of the deleted original and must never keep feeding search or
        // generation.
        knowledgeLedgerCleanup.purgeDocument(projectId, id);
        // Remaining document-derived side rows that carry no cascade: the
        // summary cache and generation jobs cannot outlive their document, the
        // change-analysis history rows referencing it go with it, and indexed
        // spec previews release the nullable reference instead of blocking the
        // delete on a foreign key.
        jdbcTemplate.update("DELETE FROM tp_doc_summary_cache WHERE document_id = ?", id);
        jdbcTemplate.update("DELETE FROM tp_qa_gen_job WHERE document_id = ?", id);
        jdbcTemplate.update("DELETE FROM tp_doc_change_analysis"
                + " WHERE old_document_id = ? OR new_document_id = ?", id, id);
        jdbcTemplate.update("UPDATE tp_api_spec_preview SET source_document_id = NULL"
                + " WHERE source_document_id = ?", id);
        jdbcTemplate.update("UPDATE tp_requirement SET source_id=NULL, updated_at=now() "
                        + "WHERE source_id=?", ExtractionSourceId.forDocument(id));
        // Anchor disposition ledger (append-only): requirement rows keep the
        // dangling anchor verbatim so recall history survives, but each one gets
        // an audit row naming the deleted document — otherwise the evidence link
        // on screen points at nothing and says nothing (the orphan family).
        // The unique key keeps a replayed delete from inserting a second row.
        jdbcTemplate.update("INSERT INTO tp_requirement_anchor_audit"
                        + " (requirement_id, anchor_document_id, reason, source)"
                        + " SELECT r.id, ?, 'source-document-deleted', 'document-delete'"
                        + " FROM tp_requirement r"
                        + " WHERE (r.source_anchor->>'documentId') ~ '^[0-9]+$'"
                        + " AND (r.source_anchor->>'documentId')::bigint = ?"
                        + " ON CONFLICT (requirement_id, anchor_document_id) DO NOTHING",
                id, id);
        jdbcTemplate.update("DELETE FROM tp_document WHERE id = ?", id);
        // Ledger hook: pending impact rows whose upstream document row just
        // died reach the consumed terminal in this round instead of waiting
        // for the daily backstop sweep (single-source component, R40).
        linkageImpactSweeper.sweepUpstream("doc", id);
        // Ledger lifetime: the process-event faces of a deleted document have no
        // owner row left, so they are purged in the same transaction — an orphan
        // stream must never stay readable under a reused id. Same transaction is
        // deliberate: the document row and its event faces go together or stay
        // together, no half-deleted state where the drawer still tails a dead job.
        eventTrimSweeper.purgeJobEvents(AiTaskEventTrimSweeper.KIND_DOC_EXTRACT, String.valueOf(id));
        eventTrimSweeper.purgeJobEvents(AiTaskEventTrimSweeper.KIND_QA_GEN, String.valueOf(id));
        artifactStorage.deleteQuietly(storageKey);
    }

    private DocumentInfo requireDocument(long id) {
        DocumentInfo current = jdbcTemplate.query(DOCUMENT_COLUMNS + " WHERE id = ?", MAPPER, id)
                .stream().findFirst().orElse(null);
        if (current == null) {
            // no-cjk-keep: pre-existing user-facing refusal text preserved verbatim
            throw new ServiceException("文档不存在（或已删除）" // no-cjk-keep: pre-existing refusal text
                    + "，请点「刷新」确认列表最新记录，无需重复删除", BizErrorCode.NOT_FOUND).withMessageKey("document.delete.not_found"); // no-cjk-keep: pre-existing refusal text
        }
        return current;
    }

    /**
     * Requirement points derived from one document: either carried through the
     * extraction source id (doc:id) or anchored to it. Soft-deleted rows are
     * excluded; the project filter keeps the anchor comparison scoped.
     */
    private List<Long> documentDerivedRequirementIds(long projectId, long documentId) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM tp_requirement WHERE project_id = ? AND deleted = 0"
                        + " AND (source_id = ?"
                        + " OR (source_anchor->>'documentId' ~ '^[0-9]+$'"
                        + " AND (source_anchor->>'documentId')::bigint = ?)) ORDER BY id",
                Long.class, projectId, ExtractionSourceId.forDocument(documentId), documentId);
    }

    /** Live test cases linked to any of the given requirement points. */
    private List<Long> casesLinkedToRequirements(List<Long> requirementIds) {
        if (requirementIds.isEmpty()) {
            return List.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(requirementIds.size(), "?"));
        return jdbcTemplate.queryForList(
                "SELECT DISTINCT cr.case_id FROM tp_case_requirement cr"
                        + " JOIN tp_test_case tc ON tc.id = cr.case_id AND tc.deleted = 0"
                        + " WHERE cr.requirement_id IN (" + placeholders + ") ORDER BY cr.case_id",
                Long.class, requirementIds.toArray());
    }

    /** Removes requirement/case link rows for one side of the pair. */
    private void deleteCaseRequirementLinks(String column, List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        if (!"case_id".equals(column) && !"requirement_id".equals(column)) {
            throw new IllegalArgumentException("unsupported link column: " + column);
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        jdbcTemplate.update("DELETE FROM tp_case_requirement WHERE " + column
                + " IN (" + placeholders + ")", ids.toArray());
    }

    private void assertProjectExists(long projectId) {
        Boolean exists = jdbcTemplate.query("SELECT 1 FROM tp_project WHERE id = ?",
                (ResultSetExtractor<Boolean>) rs -> rs.next(), projectId);
        if (exists == null || !exists) {
            throw new ServiceException("项目不存在（或已删除）"
                    + "，请先在顶栏切换项目，再进入「需求提取」页操作", BizErrorCode.NOT_FOUND).withMessageKey("document.upload.project_not_found");
        }
    }

    
    private void assertSizeAllowed(long sizeBytes) {
        int maxMb = systemConfigReader.getInt(MAX_SIZE_MB_KEY, DEFAULT_MAX_SIZE_MB);
        if (sizeBytes > (long) maxMb * 1024 * 1024) {
            throw new ServiceException("文件超过大小上限 " + maxMb + "MB，"
                    + "请拆分文档分批上传，或在「系统设置」将 ai.doc.max-size-mb 调整为更大值后重试",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.upload.file_too_large", maxMb);
        }
    }

    private void assertImageSizeAllowed(long sizeBytes) {
        int maxMb = systemConfigReader.getInt(IMAGE_MAX_MB_KEY, DEFAULT_IMAGE_MAX_MB);
        if (sizeBytes > (long) maxMb * 1024 * 1024) {
            throw new ServiceException("图片超过转录大小上限 " + maxMb + "MB，"
                    + "请压缩后重新上传，或在「系统设置」将 ai.doc.image.max-mb 调整为更大值",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.upload.image_too_large", maxMb);
        }
    }

    /** Delegates to the single digest source in common (no second hash impl). */
    private static String sha256Hex(byte[] content) {
        return Sha256Hex.of(content);
    }

    /**
     * Lineage group of a logical document = project + display name + file type
     * (single definition shared with the auto-pair query in the change-analysis
     * service, which reads the lineage_group_id column — no second naming rule).
     * Newest sibling wins the group id so a deleted root cannot fork the lineage.
     */
    private Long findLineageGroupId(long projectId, String displayName, String fileType) {
        List<Long> rows = jdbcTemplate.query(
                "SELECT lineage_group_id FROM tp_document"
                        + " WHERE project_id = ? AND name = ? AND file_type = ?"
                        + " AND lineage_group_id IS NOT NULL ORDER BY id DESC LIMIT 1",
                (rs, rowNum) -> rs.getLong(1), projectId, displayName, fileType);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
 * Group-scoped sha256 gate: identical content inside the same lineage group
 * = pointless duplicate 409; identical content under a different name is a
 */
    private void assertNotDuplicatedInGroup(String fileHash, String filename, Long lineageGroupId) {
        if (lineageGroupId == null) {
            return;
        }
        List<String> same = jdbcTemplate.query(
                "SELECT name FROM tp_document WHERE lineage_group_id = ? AND file_hash = ?"
                        + " ORDER BY id DESC LIMIT 1",
                (rs, rowNum) -> rs.getString(1), lineageGroupId, fileHash);
        if (!same.isEmpty()) {
            throw new ServiceException("文档已存在（内容与该文档已上传版本相同：" + filename + "），"
                    + "如需保留两份请改名后上传，或在「需求提取」列表「文档血缘」列查看历史版本",
                    BizErrorCode.RESOURCE_CONFLICT).withMessageKey("document.upload.duplicate_content", filename);
        }
    }

    
    private static String resolveCategory(String category) {
        if (category == null || category.isBlank()) {
            return CATEGORY_TEST_SPEC;
        }
        String upper = category.trim().toUpperCase();
        if (!CATEGORIES.contains(upper)) {
            throw new ServiceException("不支持的文档分类 " + category
                    + "，仅支持 TEST_SPEC（测试规格说明）/ REQUIREMENT_DOC（需求文档）"
                    + " / DDL_DICT（数据字典）/ REFERENCE（参考文档），"
                    + "请在「上传文档」对话框的「分类」下拉中选择，正确写法：TEST_SPEC / REQUIREMENT_DOC / DDL_DICT / REFERENCE",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.upload.category_unsupported", category);
        }
        return upper;
    }

    /**
     * Hot-update read of the extraction-participation category whitelist
     * (upper-case set). Missing row / blank value falls back to the shipped
     * default, which is the equivalence fold-in of the historical gate
     * (TEST_SPEC/REQUIREMENT_DOC/DDL_DICT on, REFERENCE off).
     */
    private java.util.Set<String> extractionAllowCategories() {
        String raw = systemConfigReader.getString(EXTRACTION_ALLOW_CATEGORIES_KEY,
                DEFAULT_EXTRACTION_ALLOW_CATEGORIES);
        java.util.Set<String> parsed = new java.util.HashSet<>();
        for (String piece : raw.split(",")) {
            String token = piece.trim().toUpperCase();
            if (!token.isEmpty()) {
                parsed.add(token);
            }
        }
        return parsed;
    }

    private Long insertPlaceholder(long projectId, String name, String fileType, String fileHash,
                                   long sizeBytes, long operatorId, String category,
                                   Long lineageGroupId, String parseToken, Long setId) {
        try {
            // Usage switches start from category-derived defaults (single source:
            // this insert). The extraction participation default comes from the
            // hot-updatable category whitelist (V415 seed, equivalence fold-in of
            // the historical !REFERENCE gate -- REFERENCE documents stay out of
            // the extraction queue, every other category stays in, never
            // tightened). Prompt and grounding participation stay on for every
            // category. lineage_group_id may be null here: the upload path
            // self-roots the first member of a fresh lineage right after this
            // insert.
            boolean useForExtraction = extractionAllowCategories().contains(category);
            return jdbcTemplate.queryForObject("""
                    INSERT INTO tp_document (project_id, name, file_type, file_hash, size_bytes,
                                            status, created_by, doc_category,
                                            use_for_extraction, use_in_case_prompt, use_in_grounding,
                                            lineage_group_id, parse_token, set_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE, TRUE, ?, ?, ?) RETURNING id
                    """, Long.class, projectId, name, fileType, fileHash, sizeBytes,
                    STATUS_PARSING, operatorId, category, useForExtraction, lineageGroupId,
                    parseToken, setId);
        } catch (DuplicateKeyException e) {
            throw new ServiceException("文档已存在（并发重复上传）"
                    + "，请点「刷新」确认已入库记录，无需再次上传", BizErrorCode.RESOURCE_CONFLICT).withMessageKey("document.upload.duplicate_concurrent");
        }
    }

    
    private String extractText(String fileType, byte[] bytes) throws IOException {
        return documentTextExtractors.extract(fileType, bytes);
    }

    /**
     * Routing decision for a PDF right after text extraction. The judgment
     * is the scanned-PDF policy over the real page count and the three
     * hot-reloadable keys.
     */
    private com.sixbean.testpike.core.document.domain.component.extractor
            .ScannedPdfRoutingPolicy.Outcome decideScannedPdf(String text, byte[] bytes) {
        int pages = pdfPageCountProbe.countPages(bytes);
        return scannedPdfRoutingPolicy.decide(text, pages,
                systemConfigReader.getBoolean(SCANNED_RASTER_ENABLED_KEY, true),
                textlessRatio(), rasterMaxPages());
    }

    private double textlessRatio() {
        String raw = systemConfigReader.getRaw(PDF_TEXTLESS_RATIO_KEY);
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PDF_TEXTLESS_RATIO;
        }
        try {
            double parsed = Double.parseDouble(raw.trim());
            if (parsed < 0) {
                return 0;
            }
            return parsed > 1 ? 1 : parsed;
        } catch (NumberFormatException malformed) {
            return DEFAULT_PDF_TEXTLESS_RATIO;
        }
    }

    private int rasterMaxPages() {
        return systemConfigReader.getInt(PDF_RASTER_MAX_PAGES_KEY, DEFAULT_PDF_RASTER_MAX_PAGES);
    }

    /**
     * Park a text-less PDF at status 0 with a fresh generation token, then
     * dispatch the transcription ride after commit — the exact channel,
     * token grammar and door the image documents already use (no second
     * write path, R40). The page rasterization itself runs on the consumer
     * side so no model call ever lands inside the upload request.
     */
    private DocumentInfo dispatchRasterTranscription(long docId, long projectId,
                                                     long operatorId, String storageKey) {
        String freshToken = java.util.UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.update("UPDATE tp_document SET status = ?, parse_token = ?, "
                        + "storage_key = ?, updated_at = now() WHERE id = ?",
                STATUS_PARSING, freshToken, storageKey, docId);
        com.sixbean.testpike.common.mq.AiDocImageParseMessage dispatch =
                new com.sixbean.testpike.common.mq.AiDocImageParseMessage(
                        docId, projectId, operatorId, freshToken);
        DocumentImageParseDispatchSync sync =
                new DocumentImageParseDispatchSync(aiGenPublisher, dispatch);
        if (org.springframework.transaction.support
                .TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support
                    .TransactionSynchronizationManager.registerSynchronization(sync);
        } else {
            sync.afterCommit();
        }
        return load(docId);
    }

    private void insertChunks(long docId, List<ChunkPiece> pieces) {
        int seq = 1;
        for (ChunkPiece piece : pieces) {
            jdbcTemplate.update("INSERT INTO tp_document_chunk (document_id, chapter, seq, content,"
                    + " token_est) VALUES (?, ?, ?, ?, ?)",
                    docId, piece.chapter(), seq, piece.content(), piece.content().length());
            seq++;
        }
    }

    private DocumentInfo markSuccess(long docId, String storageKey, int chunkCount,
                                     long projectId, long operatorId, String category) {
        jdbcTemplate.update("UPDATE tp_document SET storage_key = ?, status = ?, chunk_count = ?,"
                + " error_msg = NULL, updated_at = now() WHERE id = ?",
                storageKey, STATUS_SUCCESS, chunkCount, docId);
        if (CATEGORY_DDL_DICT.equals(category)) {
            aiGenPublisher.publishKbIngest(new AiKbIngestMessage(
                    docId, projectId, operatorId, System.currentTimeMillis(), category));
        }
        return load(docId);
    }

    private DocumentInfo markFailed(long docId, String storageKey, String errorMsg) {
        String capped = errorMsg.length() > 480 ? errorMsg.substring(0, 480) : errorMsg;
        jdbcTemplate.update("UPDATE tp_document SET storage_key = ?, status = ?, error_msg = ?,"
                + " updated_at = now() WHERE id = ?", storageKey, STATUS_FAILED, capped, docId);
        return load(docId);
    }

    private DocumentInfo load(long docId) {
        return jdbcTemplate.queryForObject(DOCUMENT_COLUMNS + " WHERE id = ?", MAPPER, docId);
    }

    @Override
    @Transactional
    @Audit(objectType = "document", action = "doc_category_update", objectId = "#id",
            after = "#result")
    public DocumentInfo updateCategory(long operatorId, long id, String category,
                                       Integer revision) {
        // 404 human-readable first (same door as get), then required-field guards,
        // then the optimistic-lock write -- rejected writes never touch the row.
        get(id);
        requireRevision(revision);
        if (category == null || category.isBlank()) {
            throw new ServiceException("修改文档分类必须给出目标分类"
                    + "（TEST_SPEC/REQUIREMENT_DOC/DDL_DICT/REFERENCE），"
                    + "请在列表行的「分类」下拉中选择目标分类，正确写法：TEST_SPEC / REQUIREMENT_DOC / DDL_DICT / REFERENCE",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.update.category_required");
        }
        String target = resolveCategory(category);
        int updated = jdbcTemplate.update(
                "UPDATE tp_document SET doc_category = ?, revision = revision + 1,"
                        + " updated_at = now() WHERE id = ? AND revision = ?",
                target, id, revision);
        if (updated == 0) {
            throw revisionConflict(id);
        }
        return load(id);
    }

    @Override
    @Transactional
    @Audit(objectType = "document", action = "doc_usage_update", objectId = "#id",
            after = "#result")
    public DocumentInfo updateUsageSwitches(long operatorId, long id, Boolean useForExtraction,
                                            Boolean useInCasePrompt, Boolean useInGrounding,
                                            Integer revision) {
        get(id);
        requireRevision(revision);
        List<String> missing = new ArrayList<>();
        if (useForExtraction == null) {
            missing.add("use_for_extraction");
        }
        if (useInCasePrompt == null) {
            missing.add("use_in_case_prompt");
        }
        if (useInGrounding == null) {
            missing.add("use_in_grounding");
        }
        if (!missing.isEmpty()) {
            throw new ServiceException("文档用途开关必须逐项给出目标值（缺少："
                    + String.join("、", missing) + "），"
                    + "请在列表行「参与用途」中逐项开启「需求提取」「用例生成」「知识接地」后保存",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.update.purpose_values_missing", String.join("、", missing));
        }
        int updated = jdbcTemplate.update(
                "UPDATE tp_document SET use_for_extraction = ?, use_in_case_prompt = ?,"
                        + " use_in_grounding = ?, revision = revision + 1, updated_at = now()"
                        + " WHERE id = ? AND revision = ?",
                useForExtraction, useInCasePrompt, useInGrounding, id, revision);
        if (updated == 0) {
            throw revisionConflict(id);
        }
        return load(id);
    }

    /** Lock token is mandatory (same posture as the V90 plugin/tool edit doors). */
    private static void requireRevision(Integer revision) {
        if (revision == null) {
            throw new ServiceException("编辑文档必须携带 revision（并发保护版本号，"
                    + "请点「刷新」回到「需求提取」列表重新打开编辑后重试）", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.update.revision_required");
        }
    }

    /** Optimistic-lock conflict, human-readable and naming the current revision. */
    private ServiceException revisionConflict(long id) {
        return new ServiceException("文档已被他人修改，请点「刷新」获取最新版本后重试（当前版本 "
                + get(id).revision() + "）", BizErrorCode.VERSION_CONFLICT);
    }

    
    @Override
    public List<Map<String, Object>> chunks(long id) {
        get(id);
        return jdbcTemplate.query("SELECT id, chapter, seq, content FROM tp_document_chunk"
                        + " WHERE document_id = ? ORDER BY seq",
                (rs, rowNum) -> {
                    Map<String, Object> chunk = new LinkedHashMap<>();
                    // AP-4 : row id exposed so the extraction chain can anchor an
                    chunk.put("id", rs.getLong("id"));
                    chunk.put("chapter", rs.getString("chapter"));
                    chunk.put("seq", rs.getInt("seq"));
                    chunk.put("content", rs.getString("content"));
                    return chunk;
                }, id);
    }

    /**
 * segment B context door. Nearest-first accumulation under the
 * hot-updatable budget keeps the decision stable: the closest neighbours
 * survive, the farthest ones drop first, and the requested chunk's own
 * text is never trimmed (it is the anchor the user clicked).
 */
    @Override
    public com.sixbean.testpike.core.document.api.dto.ChunkContext chunkContext(
            long documentId, long chunkId) {
        get(documentId);
        List<java.util.Map<String, Object>> rows = chunks(documentId);
        int index = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (((Number) rows.get(i).get("id")).longValue() == chunkId) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            // A stale or foreign chunk id is an expected answer state, not an
            // error: the record still carries the excerpt taken at adoption
            // time, so the door opens on the fallback face instead of putting
            // a 4xx on the wire (E2E zero tolerance + honest fallback).
            // No text is returned here, so a cross-document probe learns
            // nothing beyond "not in this document's chunk set".
            return new com.sixbean.testpike.core.document.api.dto.ChunkContext(
                    chunkId, 0, null, null, 0, 0, List.of(), false);
        }
        java.util.Map<String, Object> self = rows.get(index);
        int budget = resolveContextBudgetChars();
        List<com.sixbean.testpike.core.document.api.dto.ChunkNeighbor> kept =
                new java.util.ArrayList<>();
        long usedChars = 0;
        for (int i = index - 1; i >= 0 && kept.size() < 3; i--) {
            java.util.Map<String, Object> row = rows.get(i);
            String content = (String) row.get("content");
            long chars = content == null ? 0 : content.length();
            if (usedChars + chars > budget) {
                break;
            }
            usedChars += chars;
            kept.add(0, new com.sixbean.testpike.core.document.api.dto.ChunkNeighbor(
                    ((Number) row.get("id")).longValue(),
                    (String) row.get("chapter"),
                    ((Number) row.get("seq")).intValue(),
                    content));
        }
        String selfContent = (String) self.get("content");
        return new com.sixbean.testpike.core.document.api.dto.ChunkContext(
                chunkId,
                ((Number) self.get("seq")).intValue(),
                (String) self.get("chapter"),
                selfContent,
                selfContent == null ? 0 : selfContent.length(),
                index + 1,
                kept,
                true);
    }

    /** Budget read with fail-closed fallback to the shipped default. */
    private int resolveContextBudgetChars() {
        String raw = configService.getValue(CHUNK_CONTEXT_CHARS_KEY,
                String.valueOf(DEFAULT_CHUNK_CONTEXT_CHARS));
        try {
            int value = Integer.parseInt(raw.trim());
            return value < 1 ? DEFAULT_CHUNK_CONTEXT_CHARS : value;
        } catch (RuntimeException e) {
            return DEFAULT_CHUNK_CONTEXT_CHARS;
        }
    }
}
