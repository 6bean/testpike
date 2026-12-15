package com.sixbean.testpike.core.document.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.document.api.dto.SemanticBookingReceipt;
import com.sixbean.testpike.core.document.api.dto.SemanticCandidateItem;
import com.sixbean.testpike.core.document.api.dto.SemanticMatchTarget;
import com.sixbean.testpike.core.document.domain.service.DocumentImageLinkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.sixbean.testpike.core.document.api.dto.LinkedImageView;
import org.springframework.jdbc.core.ColumnMapRowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Ledger behind the picture-text matching channels. Every write here is a
 * conditional statement (NOT EXISTS / status-guarded UPDATE / ON CONFLICT),
 * so the anchor leg, the semantic leg and the human clicks are safe to replay
 * concurrently — a late duplicate never overwrites a decided row and never
 * double-books a pair.
 * <p>Threshold posture (fail-closed, same family as the stall sweeper): the
 * queue floor is read fresh on every call from tp_sys_config
 * (doc.image.match.queue-floor, seeded 0.35); a blank/garbage/out-of-range
 * value falls back to the seed rather than silently disabling the guard, and
 * a below-floor candidate is refused at the door with a -1 return instead of
 * an exception — the semantic leg books many candidates per run and one low
 * score is normal traffic, not an error.
 */
@Service
public class DocumentImageLinkServiceImpl implements DocumentImageLinkService {

    private static final Logger log = LoggerFactory.getLogger(DocumentImageLinkServiceImpl.class);

    /** Hot floor below which semantic candidates are never booked (V691 seed). */
    public static final String QUEUE_FLOOR_KEY = "doc.image.match.queue-floor";
    /** Seeded fallback when the key is unreadable; keeps the guard on. */
    static final double DEFAULT_QUEUE_FLOOR = 0.35;

    /** Feature switch of the cross-document booking leg (V724 seed, factory on). */
    public static final String CROSSDOC_ENABLED_KEY = "doc.image.crossdoc.enabled";
    /** Confidence at or above which a cross-document pair links without a human step. */
    public static final String LINK_DIRECT_THRESHOLD_KEY = "doc.image.link-direct-threshold";
    /** Seeded direct-link threshold; an unreadable value keeps the queue gate on. */
    static final double DEFAULT_LINK_DIRECT_THRESHOLD = 0.75;

    /** Door default for a non-positive topK on the digest doors (chunk + anchor). */
    static final int DEFAULT_IMAGE_DIGEST_TOPK = 3;

    /** Cap of the summary-gap keyword list (V817 seed, hot-reload). */
    public static final String MISSING_MAX_KEY = "ai.doc.image.summary.missing-max";
    /** Shortest run counted as a summary-gap keyword (V817 seed, hot-reload). */
    public static final String MISSING_MIN_LEN_KEY = "ai.doc.image.summary.missing-min-len";
    static final int DEFAULT_MISSING_MAX = 40;
    static final int DEFAULT_MISSING_MIN_LEN = 2;

    /**
     * Summary text handed to downstream generation: the model card plus the
     * reviewer supplement when one exists. One expression for every digest
     * door (chunk / requirement anchor / citation / project) so the composed
     * text cannot drift between consumers (R40).
     */
    static final String SUMMARY_EXPR =
            "(CASE WHEN i.summary_supplement IS NULL OR BTRIM(i.summary_supplement) = ''"
                    + " THEN i.transcript_summary"
                    + " ELSE i.transcript_summary || E'\\n\\n【人工补充】' || i.summary_supplement END)"; // no-cjk-keep: prompt-facing section label for the reviewer supplement

    /** Anchor JSONB reader — stateless, thread-safe, never throws out. */
    private static final com.fasterxml.jackson.databind.ObjectMapper ANCHOR_MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    static final String CHANNEL_ANCHOR = "anchor";
    static final String CHANNEL_SEMANTIC = "semantic";
    static final String STATUS_LINKED = "linked";
    static final String STATUS_PENDING = "pending_confirm";
    static final String STATUS_REJECTED = "rejected";

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ConfigService configService;
    private final com.sixbean.testpike.core.document.domain.service.DocumentService documentService;
    private final com.sixbean.testpike.core.events.domain.service.AiGenPublisher aiGenPublisher;

    public DocumentImageLinkServiceImpl(NamedParameterJdbcTemplate namedJdbc,
                                        ConfigService configService,
                                        com.sixbean.testpike.core.document.domain.service.DocumentService documentService,
                                        com.sixbean.testpike.core.events.domain.service.AiGenPublisher aiGenPublisher) {
        this.namedJdbc = namedJdbc;
        this.configService = configService;
        this.documentService = documentService;
        this.aiGenPublisher = aiGenPublisher;
    }

    @Override
    public int linkAnchoredForDocument(long documentId) {
        List<Map<String, Object>> assets = namedJdbc.query(
                "SELECT i.id AS image_id, i.anchor_heading AS heading"
                        + " FROM tp_document_image i WHERE i.document_id = :doc"
                        + " AND i.transcribe_status = 'done' AND i.anchor_heading IS NOT NULL"
                        + " AND NOT EXISTS (SELECT 1 FROM tp_document_image_link l"
                        + "  WHERE l.image_id = i.id AND l.channel = 'anchor')",
                new MapSqlParameterSource("doc", documentId), new ColumnMapRowMapper());
        int booked = 0;
        for (Map<String, Object> asset : assets) {
            long imageId = ((Number) asset.get("image_id")).longValue();
            String heading = (String) asset.get("heading");
            Long chunkId = firstChunkInChapter(documentId, heading);
            if (chunkId == null) {
                continue; // heading names no extracted chapter: no structural evidence
            }
            booked += insertAnchorRow(imageId, chunkId, documentId);
        }
        return booked;
    }

    @Override
    public long bookSemanticCandidate(long imageId, long chunkId, double confidence) {
        if (confidence < 0 || confidence > 1) {
            throw new ServiceException("图文匹配置信度必须落在 0~1 之间，当前值 " + confidence
                    + " 超出范围；示例：0.8，请核对检索通道返回的相似度取值", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.image_confidence_range", confidence);
        }
        requireSameDocument(imageId, chunkId);
        if (confidence < readQueueFloor()) {
            return -1; // below the floor: refused at the door, nothing is booked
        }
        Long existing = existingSemanticLink(imageId, chunkId);
        if (existing != null) {
            if (!isDecidedRow(existing)) {
                return existing; // pending row already waits in the queue: refresh-free no-op
            }
            int refreshed = namedJdbc.update(
                    "UPDATE tp_document_image_link SET confidence = :conf, status = 'pending_confirm',"
                            + " updated_at = now() WHERE id = :id AND status = 'rejected'",
                    new MapSqlParameterSource().addValue("conf", confidence).addValue("id", existing));
            if (refreshed == 1) {
                return existing; // a refused pair may be re-candidated by a better score
            }
            return existing; // raced onto a decided state again: leave the human word standing
        }
        namedJdbc.update(
                "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id, channel,"
                        + " confidence, status) SELECT :img, :chunk, d.document_id, 'semantic', :conf,"
                        + " 'pending_confirm' FROM tp_document_image d WHERE d.id = :img"
                        + " ON CONFLICT (image_id, chunk_id, channel) DO NOTHING",
                new MapSqlParameterSource()
                        .addValue("img", imageId).addValue("chunk", chunkId)
                        .addValue("conf", confidence));
        Long booked = existingSemanticLink(imageId, chunkId);
        if (booked == null) {
            throw new ServiceException("图文匹配候选入账失败（资产 " + imageId + " 或章节 " + chunkId
                    + " 在写入瞬间已不可用），请待文档解析完成后在「图文确认队列」重新发起匹配", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.semantic_booking_lost", imageId, chunkId);
        }
        return booked;
    }

    @Override
    public SemanticBookingReceipt bookSemanticCandidates(long documentId, long imageAssetId,
                                                         List<SemanticCandidateItem> candidates) {
        requireAssetOfDocument(documentId, imageAssetId);
        if (candidates == null || candidates.isEmpty()) {
            return SemanticBookingReceipt.empty();
        }
        double floor = readQueueFloor();
        int booked = 0;
        int belowFloor = 0;
        int alreadyBooked = 0;
        int rejected = 0;
        for (SemanticCandidateItem candidate : candidates) {
            if (candidate == null || candidate.chunkId() == null || candidate.confidence() == null
                    || candidate.confidence() < 0 || candidate.confidence() > 1) {
                rejected++; // a malformed pair is refused at the door, the batch continues
                continue;
            }
            if (candidate.confidence() < floor) {
                belowFloor++;
                continue;
            }
            Long existing = existingSemanticLink(imageAssetId, candidate.chunkId());
            try {
                long linkId = bookSemanticCandidate(imageAssetId, candidate.chunkId(),
                        candidate.confidence());
                if (linkId < 0) {
                    belowFloor++;
                } else if (existing == null) {
                    booked++;
                } else if (isDecidedRow(existing)) {
                    booked++; // a previously refused pair re-entered the queue
                } else {
                    alreadyBooked++;
                }
            } catch (ServiceException foreignPair) {
                rejected++; // ownership guard tripped: count it, never abort the rest
            }
        }
        return new SemanticBookingReceipt(booked, belowFloor, alreadyBooked, rejected);
    }

    @Override
    public SemanticBookingReceipt bookCrossDocumentCandidates(long imageAssetId, long targetDocumentId,
                                                              List<SemanticCandidateItem> candidates) {
        if (!crossdocEnabled()) {
            throw new ServiceException("跨文档图文匹配当前未启用（参数 doc.image.crossdoc.enabled），"
                    + "可在「系统设置」的文档参数中打开后重试；本次未入账任何候选",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.crossdoc_disabled");
        }
        Map<String, Object> asset = queryAssetOwner(imageAssetId);
        long targetProject = queryForLong("SELECT project_id FROM tp_document WHERE id = :doc",
                "doc", targetDocumentId);
        if (targetProject < 0) {
            throw new ServiceException("目标文档 " + targetDocumentId
                    + " 不存在或已删除，请回到「文档管理」确认文档后重新发起匹配",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.target_document_missing", targetDocumentId);
        }
        long imageProject = ((Number) asset.get("project_id")).longValue();
        if (imageProject != targetProject) {
            throw new ServiceException("图片资产 " + imageAssetId + " 属于项目 " + imageProject
                    + "，目标文档 " + targetDocumentId + " 属于项目 " + targetProject
                    + "，跨项目不能建立图文匹配；请先在「文档管理」把两份文档归入同一项目或同一文档集",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.cross_project_pair", imageAssetId, imageProject, targetDocumentId, targetProject);
        }
        long imageDocumentId = ((Number) asset.get("document_id")).longValue();
        if (imageDocumentId == targetDocumentId) {
            return bookSemanticCandidates(targetDocumentId, imageAssetId, candidates);
        }
        if (candidates == null || candidates.isEmpty()) {
            return SemanticBookingReceipt.empty();
        }
        double floor = readQueueFloor();
        double direct = readDirectThreshold();
        if (direct < floor) {
            direct = floor; // a misordered pair must never leave a hole between tiers
        }
        int booked = 0;
        int belowFloor = 0;
        int alreadyBooked = 0;
        int rejected = 0;
        for (SemanticCandidateItem candidate : candidates) {
            if (candidate == null || candidate.chunkId() == null || candidate.confidence() == null
                    || candidate.confidence() < 0 || candidate.confidence() > 1) {
                rejected++; // a malformed pair is refused at the door, the batch continues
                continue;
            }
            if (candidate.confidence() < floor) {
                belowFloor++;
                continue;
            }
            long chunkOwner = queryForLong("SELECT document_id FROM tp_document_chunk WHERE id = :id",
                    "id", candidate.chunkId());
            if (chunkOwner != targetDocumentId) {
                rejected++; // chapters outside the named target document do not belong to this pass
                continue;
            }
            String tier = candidate.confidence() >= direct ? STATUS_LINKED : STATUS_PENDING;
            Long existing = existingSemanticLink(imageAssetId, candidate.chunkId());
            if (existing != null && !isDecidedRow(existing)) {
                alreadyBooked++; // a pending or human-linked row stands untouched
                continue;
            }
            if (existing != null) {
                namedJdbc.update(
                        "UPDATE tp_document_image_link SET confidence = :conf, status = :status,"
                                + " updated_at = now() WHERE id = :id AND status = 'rejected'",
                        new MapSqlParameterSource().addValue("conf", candidate.confidence())
                                .addValue("status", tier).addValue("id", existing));
                booked++; // a refused pair may re-candidate, now into its own tier
                continue;
            }
            namedJdbc.update(
                    "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id, channel,"
                            + " confidence, status) VALUES (:img, :chunk, :doc, 'semantic', :conf,"
                            + " :status) ON CONFLICT (image_id, chunk_id, channel) DO NOTHING",
                    new MapSqlParameterSource()
                            .addValue("img", imageAssetId).addValue("chunk", candidate.chunkId())
                            .addValue("doc", targetDocumentId).addValue("conf", candidate.confidence())
                            .addValue("status", tier));
            Long landed = existingSemanticLink(imageAssetId, candidate.chunkId());
            if (landed == null) {
                throw new ServiceException("跨文档图文候选入账失败（图片 " + imageAssetId
                        + " 或章节 " + candidate.chunkId()
                        + " 在写入瞬间已不可用），请到「文档管理」列表对该文档点「重新解析」重新发起图文匹配，"
                        + "候选进度可在同行「图文确认」入口查看",
                        BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.crossdoc_booking_lost", imageAssetId, candidate.chunkId());
            }
            booked++;
        }
        return new SemanticBookingReceipt(booked, belowFloor, alreadyBooked, rejected);
    }

    /** Owning document and project of one picture asset, the cross-document scope guard's anchor. */
    private Map<String, Object> queryAssetOwner(long imageAssetId) {
        List<Map<String, Object>> rows = namedJdbc.query(
                "SELECT i.document_id, d.project_id FROM tp_document_image i"
                        + " JOIN tp_document d ON d.id = i.document_id WHERE i.id = :img",
                new MapSqlParameterSource("img", imageAssetId), new ColumnMapRowMapper());
        if (rows.isEmpty()) {
            throw new ServiceException("图片资产 " + imageAssetId + " 不存在或已随文档删除被清理，"
                    + "请在「文档管理」页通过「上传文档」重新上传该原型图（支持 .png/.jpg/.webp），"
                    + "再对该文档点「重新解析」发起图文匹配", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.asset_missing", imageAssetId);
        }
        return rows.get(0);
    }

    /** Single long read for scope guards; -1 when the row is gone. */
    private long queryForLong(String sql, String paramName, long value) {
        List<Long> found = namedJdbc.queryForList(sql, new MapSqlParameterSource(paramName, value),
                Long.class);
        return found.isEmpty() ? -1L : found.get(0);
    }

    /** The cross-document leg is on unless an operator explicitly switched it off. */
    private boolean crossdocEnabled() {
        String raw = configService.getValue(CROSSDOC_ENABLED_KEY, "true");
        return raw == null || !"false".equalsIgnoreCase(raw.trim());
    }

    @Override
    public List<SemanticMatchTarget> pendingSemanticTargets(long documentId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return namedJdbc.query(
                "SELECT i.id AS image_id, i.transcript_summary AS summary,"
                        + " i.anchor_heading AS heading FROM tp_document_image i"
                        + " WHERE i.document_id = :doc AND i.transcribe_status = 'done'"
                        + " AND i.transcript_summary IS NOT NULL AND BTRIM(i.transcript_summary) <> ''"
                        + " AND i.rescan_attempts < :attemptCap"
                        + " AND NOT EXISTS (SELECT 1 FROM tp_document_image_link l"
                        + "  WHERE l.image_id = i.id AND l.channel = 'semantic')"
                        + " ORDER BY i.para_index LIMIT :lim",
                new MapSqlParameterSource().addValue("doc", documentId)
                        .addValue("attemptCap", rescanAttemptCap())
                        .addValue("lim", limit),
                (rs, rowNum) -> new SemanticMatchTarget(
                        rs.getLong("image_id"), rs.getString("summary"), rs.getString("heading")));
    }

    @Override
    public java.util.List<com.sixbean.testpike.core.document.api.dto.ImageMatchRescanCandidate>
            listRescanCandidateDocs(int limit) {
        if (limit <= 0) {
            return java.util.List.of();
        }
        return namedJdbc.query(
                "SELECT DISTINCT i.document_id AS document_id, d.project_id AS project_id"
                        + " FROM tp_document_image i JOIN tp_document d ON d.id = i.document_id"
                        + " WHERE i.transcribe_status = 'done'"
                        + " AND i.transcript_summary IS NOT NULL AND BTRIM(i.transcript_summary) <> ''"
                        + " AND i.rescan_attempts < :attemptCap"
                        + " AND NOT EXISTS (SELECT 1 FROM tp_document_image_link l"
                        + "  WHERE l.image_id = i.id AND l.channel = 'semantic')"
                        // Own chapters serve the same-document pass; a picture
                        // that is a document of its own (no chunks at all)
                        // joins the sweep once the project owns any chaptered
                        // document for the cross-document channel to match
                        // against, and stays out of it in a textless project.
                        + " AND (EXISTS (SELECT 1 FROM tp_document_chunk c"
                        + "   WHERE c.document_id = i.document_id)"
                        + "  OR EXISTS (SELECT 1 FROM tp_document_chunk pc"
                        + "   JOIN tp_document pd ON pd.id = pc.document_id"
                        + "   WHERE pd.project_id = d.project_id))"
                        + " ORDER BY i.document_id LIMIT :lim",
                new MapSqlParameterSource().addValue("attemptCap", rescanAttemptCap())
                        .addValue("lim", limit),
                (rs, rowNum) -> new com.sixbean.testpike.core.document.api.dto.ImageMatchRescanCandidate(
                        rs.getLong("document_id"), rs.getLong("project_id")));
    }

    /**
     * Hot key for the bounded semantic-sweep retry: pictures at or above this
     * many reported attempts leave both rescan read doors. A missing,
     * unreadable or non-positive stored value falls back to the factory
     * default — the sweep may widen or narrow, it can never be switched off
     * through this door (the new-chunk re-link channel stays alive).
     */
    private static final String RESCAN_ATTEMPT_CAP_KEY = "doc.image.rescan-attempt-cap";
    private static final int RESCAN_ATTEMPT_CAP_DEFAULT = 12;

    private int rescanAttemptCap() {
        return readPositiveIntConfig(RESCAN_ATTEMPT_CAP_KEY, RESCAN_ATTEMPT_CAP_DEFAULT);
    }

    /** One sweep attempt per listed picture (the rescan reporting door). */
    @Override
    public void recordRescanAttempts(List<Long> imageAssetIds) {
        if (imageAssetIds == null || imageAssetIds.isEmpty()) {
            return;
        }
        namedJdbc.update(
                "UPDATE tp_document_image SET rescan_attempts = rescan_attempts + 1"
                        + " WHERE id IN (:ids)",
                new MapSqlParameterSource("ids", imageAssetIds));
    }

    /**
     * One sweep attempt for every still-pending picture of a document whose
     * sweep leg failed before per-picture accounting was possible, so a
     * poison document cannot retry forever either.
     */
    @Override
    public void recordRescanAttemptsForPending(long documentId) {
        namedJdbc.update(
                "UPDATE tp_document_image i SET rescan_attempts = i.rescan_attempts + 1"
                        + " WHERE i.document_id = :doc AND i.transcribe_status = 'done'"
                        + " AND i.transcript_summary IS NOT NULL AND BTRIM(i.transcript_summary) <> ''"
                        + " AND NOT EXISTS (SELECT 1 FROM tp_document_image_link l"
                        + "  WHERE l.image_id = i.id AND l.channel = 'semantic')",
                new MapSqlParameterSource("doc", documentId));
    }

    /** Door guard: the asset must exist and belong to this document. */
    private void requireAssetOfDocument(long documentId, long imageAssetId) {
        List<Long> owners = namedJdbc.queryForList(
                "SELECT document_id FROM tp_document_image WHERE id = :img",
                new MapSqlParameterSource("img", imageAssetId), Long.class);
        if (owners.isEmpty()) {
            throw new ServiceException("内嵌图资产 " + imageAssetId + " 不存在（可能已随文档重新解析被清理），"
                    + "请到「需求文档」页重新上传源文档触发采集，采集完成后在「图文确认队列」发起图文匹配",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.inline_asset_missing", imageAssetId);
        }
        if (owners.get(0) != documentId) {
            throw new ServiceException("内嵌图资产 " + imageAssetId + " 属于文档 " + owners.get(0)
                    + "，不是本次提交的文档 " + documentId + "；请在该资产所属文档的「图文确认队列」重新发起匹配",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.inline_asset_foreign", imageAssetId, owners.get(0), documentId);
        }
    }

    /** Largest page the queue door will serve; the page widget shows far fewer. */
    private static final int QUEUE_MAX_SIZE = 200;

    @Override
    public com.sixbean.testpike.core.document.api.dto.ImageLinkQueuePage queuePage(
            long documentId, String status, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), QUEUE_MAX_SIZE);
        String wanted = (status == null || status.isBlank()) ? STATUS_PENDING : status.trim();
        if (!wanted.equals(STATUS_PENDING) && !wanted.equals(STATUS_LINKED)
                && !wanted.equals(STATUS_REJECTED)) {
            throw new ServiceException("图文确认队列的状态筛选值「" + status + "」不是可用取值；"
                    + "请在「图文确认队列」页顶部的状态筛选中选择：待确认 / 已挂接 / 已拒绝",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.queue_status_invalid", status);
        }
        Long total = namedJdbc.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE document_id = :doc AND status = :st",
                new MapSqlParameterSource().addValue("doc", documentId).addValue("st", wanted),
                Long.class);
        List<com.sixbean.testpike.core.document.api.dto.ImageLinkQueueRow> items = namedJdbc.query(
                "SELECT l.id AS link_id, l.image_id, l.chunk_id, l.channel, l.confidence,"
                        + " l.status, l.created_at, i.file_name, i.transcript_summary,"
                        + " i.summary_supplement, i.ocr_status,"
                        + " char_length(i.ocr_text) AS ocr_text_chars, c.chapter"
                        + " FROM tp_document_image_link l"
                        + " JOIN tp_document_image i ON i.id = l.image_id"
                        + " JOIN tp_document_chunk c ON c.id = l.chunk_id"
                        + " WHERE l.document_id = :doc AND l.status = :st"
                        + " ORDER BY l.confidence DESC, l.created_at DESC, l.id DESC"
                        + " LIMIT :lim OFFSET :off",
                new MapSqlParameterSource().addValue("doc", documentId).addValue("st", wanted)
                        .addValue("lim", safeSize).addValue("off", (long) (safePage - 1) * safeSize),
                (rs, rowNum) -> new com.sixbean.testpike.core.document.api.dto.ImageLinkQueueRow(
                        rs.getLong("link_id"), rs.getLong("image_id"), rs.getLong("chunk_id"),
                        rs.getString("file_name"), rs.getString("transcript_summary"),
                        rs.getString("chapter"), rs.getString("channel"),
                        rs.getDouble("confidence"), rs.getString("status"),
                        rs.getTimestamp("created_at").toLocalDateTime(),
                        rs.getString("summary_supplement"),
                        ocrStatusOf(rs), ocrCharsOf(rs)));
        return new com.sixbean.testpike.core.document.api.dto.ImageLinkQueuePage(
                items, total == null ? 0L : total, safePage, safeSize);
    }

    @Override
    public void confirm(long documentId, long linkId) {
        requireLinkOfDocument(documentId, linkId);
        transition(linkId, STATUS_PENDING, STATUS_LINKED);
    }

    @Override
    public void reject(long documentId, long linkId) {
        requireLinkOfDocument(documentId, linkId);
        transition(linkId, STATUS_PENDING, STATUS_REJECTED);
    }

    @Override
    public String viewUrlForLink(long documentId, long linkId) {
        requireLinkOfDocument(documentId, linkId);
        Long imageId = namedJdbc.queryForObject(
                "SELECT image_id FROM tp_document_image_link WHERE id = :id",
                new MapSqlParameterSource("id", linkId), Long.class);
        return documentService.grantImageAssetViewUrl(imageId == null ? -1L : imageId);
    }

    @Override
    public com.sixbean.testpike.core.document.api.dto.ImageLinkOcrText ocrTextForLink(long documentId, long linkId) {
        requireLinkOfDocument(documentId, linkId);
        Long imageId = namedJdbc.queryForObject(
                "SELECT image_id FROM tp_document_image_link WHERE id = :id",
                new MapSqlParameterSource("id", linkId), Long.class);
        List<Map<String, Object>> rows = namedJdbc.queryForList(
                "SELECT i.ocr_text, i.ocr_engine, i.ocr_status, i.ocr_at, i.ocr_error,"
                        + " i.transcript_summary, i.summary_supplement, " + SUMMARY_EXPR + " AS summary_text"
                        + " FROM tp_document_image i WHERE i.id = :img",
                new MapSqlParameterSource("img", imageId == null ? -1L : imageId));
        if (rows.isEmpty()) {
            throw new ServiceException("图文匹配记录 " + linkId + " 的图片资产已不存在（可能已随文档重新解析被清理），" // no-cjk-keep: user-facing refusal text, locale key below
                    + "请回到「图文确认队列」刷新列表后重新处理", BizErrorCode.NOT_FOUND) // no-cjk-keep: user-facing refusal text, locale key below
                    .withMessageKey("document.imageLink.link_missing", linkId);
        }
        Map<String, Object> row = rows.get(0);
        Integer status = numberOf(row.get("ocr_status"));
        if (status == null) {
            throw new ServiceException("这张图还没有留档的 OCR 文本：留档跟随图片摘要一起采集，" // no-cjk-keep: user-facing refusal text, locale key below
                    + "可能这张图出摘要时留档开关还没打开，也可能这之前就完成了摘要；" // no-cjk-keep: user-facing refusal text, locale key below
                    + "请到「系统设置」确认「原型图 OCR 文本留档」(ai.doc.image.ocr-archive) 已开启，" // no-cjk-keep: user-facing refusal text, locale key below
                    + "再在「需求文档」页对本文档重新解析图片，摘要与文本会一并生成", // no-cjk-keep: user-facing refusal text, locale key below
                    BizErrorCode.NOT_FOUND).withMessageKey("document.imageLink.ocr_not_archived", linkId);
        }
        String text = (String) row.get("ocr_text");
        int chars = text == null ? 0 : text.length();
        java.sql.Timestamp at = (java.sql.Timestamp) row.get("ocr_at");
        var gap = com.sixbean.testpike.core.document.domain.component.ImageSummaryGapKeywords.compute(
                (String) row.get("summary_text"), text,
                readPositiveIntConfig(MISSING_MIN_LEN_KEY, DEFAULT_MISSING_MIN_LEN),
                readPositiveIntConfig(MISSING_MAX_KEY, DEFAULT_MISSING_MAX));
        return new com.sixbean.testpike.core.document.api.dto.ImageLinkOcrText(
                status, (String) row.get("ocr_engine"),
                at == null ? null : at.toLocalDateTime(), text, chars, (String) row.get("ocr_error"),
                gap.keywords(), gap.reason());
    }

    /** Archive state column of the queue join; null (never archived) stays null. */
    private Integer ocrStatusOf(java.sql.ResultSet rs) throws java.sql.SQLException {
        Object value = rs.getObject("ocr_status");
        return numberOf(value);
    }

    /** Character count of the archived text; null when there is no text. */
    private Integer ocrCharsOf(java.sql.ResultSet rs) throws java.sql.SQLException {
        Object value = rs.getObject("ocr_text_chars");
        return numberOf(value);
    }

    private Integer numberOf(Object value) {
        return value instanceof Number number ? Integer.valueOf(number.intValue()) : null;
    }

    @Override
    public String saveSummarySupplement(long documentId, long linkId, String supplement, long operatorId) {
        requireLinkOfDocument(documentId, linkId);
        Long imageId = namedJdbc.queryForObject(
                "SELECT image_id FROM tp_document_image_link WHERE id = :id",
                new MapSqlParameterSource("id", linkId), Long.class);
        if (imageId == null) {
            throw new ServiceException("图文匹配记录 " + linkId + " 的图片资产已不存在（可能已随文档重新解析被清理），" // no-cjk-keep: user-facing refusal text, locale key below
                    + "请回到「图文确认队列」刷新列表后重新处理", BizErrorCode.NOT_FOUND) // no-cjk-keep: user-facing refusal text, locale key below
                    .withMessageKey("document.imageLink.link_missing", linkId);
        }
        String trimmed = supplement == null ? "" : supplement.strip();
        String stored = trimmed.isEmpty() ? null : trimmed;
        namedJdbc.update(
                "UPDATE tp_document_image SET summary_supplement = :supp,"
                        + " supplement_by = :by, supplement_at = now() WHERE id = :img",
                new MapSqlParameterSource("supp", stored)
                        .addValue("by", stored == null ? null : operatorId)
                        .addValue("img", imageId));
        return stored;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public com.sixbean.testpike.core.document.api.dto.ImageAssetRerunReceipt retranscribe(
            long documentId, long linkId, long operatorId) {
        requireLinkOfDocument(documentId, linkId);
        List<Map<String, Object>> assets = namedJdbc.query(
                "SELECT i.id AS image_id, i.transcribe_status AS status, d.project_id AS project_id"
                        + " FROM tp_document_image_link l"
                        + " JOIN tp_document_image i ON i.id = l.image_id"
                        + " JOIN tp_document d ON d.id = l.document_id"
                        + " WHERE l.id = :id",
                new MapSqlParameterSource("id", linkId), new ColumnMapRowMapper());
        if (assets.isEmpty()) {
            throw new ServiceException("图文匹配记录 " + linkId + " 的图片资产已不存在（可能已随文档重新解析被清理），" // no-cjk-keep: user-facing refusal text, locale key below
                    + "请回到「图文确认队列」刷新列表后重新处理", BizErrorCode.NOT_FOUND) // no-cjk-keep: user-facing refusal text, locale key below
                    .withMessageKey("document.imageLink.link_missing", linkId);
        }
        Map<String, Object> asset = assets.get(0);
        long imageId = ((Number) asset.get("image_id")).longValue();
        long projectId = ((Number) asset.get("project_id")).longValue();
        String status = String.valueOf(asset.get("status"));
        String token = java.util.UUID.randomUUID().toString().replace("-", "");
        // Only a settled picture can start again: a pending/running row already
        // owns a run, and a second click would put two runs on one picture.
        int reset = namedJdbc.update(
                "UPDATE tp_document_image SET transcribe_status = 'pending', transcribe_error = NULL,"
                        + " transcribe_token = :token, updated_at = now()"
                        + " WHERE id = :img AND transcribe_status IN ('done', 'failed')",
                new MapSqlParameterSource("token", token).addValue("img", imageId));
        if (reset == 0) {
            throw new ServiceException("内嵌图 " + imageId + " 当前的转录状态是 " + status // no-cjk-keep: user-facing refusal text, locale key below
                    + "，已有一轮转录在途；请等这一轮结束（队列行状态变为已完成或失败）后再点「重新提取」", // no-cjk-keep: user-facing refusal text, locale key below
                    BizErrorCode.RESOURCE_CONFLICT)
                    .withMessageKey("document.imageLink.rerun_in_flight", imageId, status);
        }
        com.sixbean.testpike.common.mq.AiDocImageParseMessage dispatch =
                new com.sixbean.testpike.common.mq.AiDocImageParseMessage(
                        documentId, projectId, operatorId, token, imageId);
        com.sixbean.testpike.core.document.domain.component.DocumentImageParseDispatchSync sync =
                new com.sixbean.testpike.core.document.domain.component.DocumentImageParseDispatchSync(
                        aiGenPublisher, dispatch);
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(sync);
        } else {
            sync.afterCommit();
        }
        log.info("Single-picture rerun dispatched documentId={} assetId={}", documentId, imageId);
        return new com.sixbean.testpike.core.document.api.dto.ImageAssetRerunReceipt(
                imageId, token, "pending");
    }

    /** Click guard: the row must belong to this document; a foreign click names both ids. */
    private void requireLinkOfDocument(long documentId, long linkId) {
        List<Long> owners = namedJdbc.queryForList(
                "SELECT document_id FROM tp_document_image_link WHERE id = :id",
                new MapSqlParameterSource("id", linkId), Long.class);
        if (owners.isEmpty()) {
            throw new ServiceException("图文匹配记录 " + linkId + " 不存在（可能已随文档重新解析被清理），"
                    + "请回到「图文确认队列」刷新列表后重新处理", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.link_missing", linkId);
        }
        if (owners.get(0) != documentId) {
            throw new ServiceException("图文匹配记录 " + linkId + " 属于文档 " + owners.get(0)
                    + "，不是本次操作的文档 " + documentId
                    + "；请打开该记录所属文档的「图文确认队列」处理", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.link_foreign_document", linkId, owners.get(0), documentId);
        }
    }

    /** Chapter exact match, nearest first: when a chapter spans several chunks the opening chunk wins. */
    private Long firstChunkInChapter(long documentId, String heading) {
        List<Long> ids = namedJdbc.queryForList(
                "SELECT id FROM tp_document_chunk WHERE document_id = :doc"
                        + " AND BTRIM(chapter) = BTRIM(:heading) ORDER BY seq LIMIT 1",
                new MapSqlParameterSource().addValue("doc", documentId).addValue("heading", heading),
                Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private int insertAnchorRow(long imageId, long chunkId, long documentId) {
        return namedJdbc.update(
                "INSERT INTO tp_document_image_link (image_id, chunk_id, document_id, channel,"
                        + " confidence, status) VALUES (:img, :chunk, :doc, 'anchor', 1.0, 'linked')"
                        + " ON CONFLICT (image_id, chunk_id, channel) DO NOTHING",
                new MapSqlParameterSource()
                        .addValue("img", imageId).addValue("chunk", chunkId).addValue("doc", documentId));
    }

    /** Ownership guard: an asset and a chunk from different documents is a wiring bug, refused naming both ids. */
    private void requireSameDocument(long imageId, long chunkId) {
        List<Map<String, Object>> pair = namedJdbc.query(
                "SELECT i.document_id AS img_doc, c.document_id AS chunk_doc"
                        + " FROM tp_document_image i, tp_document_chunk c"
                        + " WHERE i.id = :img AND c.id = :chunk",
                new MapSqlParameterSource().addValue("img", imageId).addValue("chunk", chunkId),
                new ColumnMapRowMapper());
        if (pair.isEmpty()) {
            throw new ServiceException("图文匹配入账被拒绝：图片资产 " + imageId + " 或章节 " + chunkId
                    + " 不存在（可能已随文档重新解析被清理），请从该文档的「图文确认队列」重新发起匹配",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.pair_missing", imageId, chunkId);
        }
        long imgDoc = ((Number) pair.get(0).get("img_doc")).longValue();
        long chunkDoc = ((Number) pair.get(0).get("chunk_doc")).longValue();
        if (imgDoc != chunkDoc) {
            throw new ServiceException("图文匹配入账被拒绝：图片资产 " + imageId + " 属于文档 " + imgDoc
                    + "，章节 " + chunkId + " 属于文档 " + chunkDoc + "，两者不在同一文档内无法建立匹配；"
                    + "请在图片所属文档的「图文确认队列」页重新选择章节", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.pair_foreign_docs", imageId, imgDoc, chunkId, chunkDoc);
        }
    }

    private Long existingSemanticLink(long imageId, long chunkId) {
        List<Long> ids = namedJdbc.queryForList(
                "SELECT id FROM tp_document_image_link WHERE image_id = :img AND chunk_id = :chunk"
                        + " AND channel = 'semantic'",
                new MapSqlParameterSource().addValue("img", imageId).addValue("chunk", chunkId),
                Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private boolean isDecidedRow(long linkId) {
        Integer rejected = namedJdbc.queryForObject(
                "SELECT count(*) FROM tp_document_image_link WHERE id = :id AND status = 'rejected'",
                new MapSqlParameterSource("id", linkId), Integer.class);
        return rejected != null && rejected == 1;
    }

    /** One-click doors: only a pending_confirm row may flip; the refusal names the current state. */
    private void transition(long linkId, String from, String to) {
        int moved = namedJdbc.update(
                "UPDATE tp_document_image_link SET status = :to, updated_at = now()"
                        + " WHERE id = :id AND status = :from",
                new MapSqlParameterSource()
                        .addValue("to", to).addValue("id", linkId).addValue("from", from));
        if (moved == 1) {
            return;
        }
        List<String> current = namedJdbc.queryForList(
                "SELECT status FROM tp_document_image_link WHERE id = :id",
                new MapSqlParameterSource("id", linkId), String.class);
        if (current.isEmpty()) {
            throw new ServiceException("图文匹配记录 " + linkId + " 不存在（可能已随文档重新解析被清理），"
                    + "如需恢复该图示的匹配，可在「文档管理」对该文档「重新解析」，"
                    + "解析完成后候选会重新进入队列", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.transition_row_missing", linkId);
        }
        String label = switch (current.get(0)) {
            case STATUS_LINKED -> "已挂接";
            case STATUS_REJECTED -> "已拒绝";
            default -> current.get(0);
        };
        throw new ServiceException("该图文匹配记录 " + linkId + " 当前已是「" + label + "」状态，本次未做变更；"
                + "队列只处理「待确认」的记录。如需修正这条匹配，可在「文档管理」对该文档"
                + "「重新解析」，解析完成后候选会重新进入队列", BizErrorCode.VALIDATION_ERROR).withMessageKey("document.imageLink.transition_already_decided", linkId, label);
    }

    private double readQueueFloor() {
        return readUnitIntervalConfig(QUEUE_FLOOR_KEY, DEFAULT_QUEUE_FLOOR);
    }

    /**
     * Positive integer config read for the summary-gap bounds: a blank, garbage
     * or non-positive stored value falls back to the factory default instead of
     * silently disabling the bound.
     */
    private int readPositiveIntConfig(String key, int fallback) {
        String raw = configService.getValue(key, String.valueOf(fallback));
        try {
            int value = Integer.parseInt(raw.trim());
            if (value > 0) {
                return value;
            }
        } catch (RuntimeException blankOrGarbage) {
            // fall through to the factory default
        }
        log.warn("config '{}' unreadable as a positive number, falling back to {}", key, fallback);
        return fallback;
    }

    /** Direct-link tier of the cross-document door (V724 seed, hot-reload). */
    private double readDirectThreshold() {
        return readUnitIntervalConfig(LINK_DIRECT_THRESHOLD_KEY, DEFAULT_LINK_DIRECT_THRESHOLD);
    }

    /** Shared 0..1 config read: an unreadable value must never mean "book everything". */
    private double readUnitIntervalConfig(String key, double seedFallback) {
        String raw = configService.getValue(key, String.valueOf(seedFallback));
        try {
            double value = Double.parseDouble(raw.trim());
            if (value >= 0 && value <= 1) {
                return value;
            }
        } catch (RuntimeException blankOrGarbage) {
            // fall through to the seed: a mistyped key keeps the guard on
        }
        log.warn("confidence config '{}' unreadable as a 0..1 number, falling back to {}",
                key, seedFallback);
        return seedFallback;
    }

    @Override
    public List<LinkedImageView> linkedDigestsByChunk(long documentId, int topK) {
        int cap = Math.max(1, Math.min(10, topK));
        String sql = "SELECT chunk_id, image_id, anchor_heading, summary, confidence, channel FROM ("
                + " SELECT l.chunk_id, i.id AS image_id, i.anchor_heading,"
                + "        " + SUMMARY_EXPR + " AS summary, l.confidence, l.channel,"
                + "        ROW_NUMBER() OVER (PARTITION BY l.chunk_id"
                + "            ORDER BY l.confidence DESC, l.id ASC) AS rn"
                + "   FROM tp_document_image_link l"
                + "   JOIN tp_document_image i ON i.id = l.image_id"
                + "  WHERE l.document_id = :doc AND l.status = 'linked'"
                + "    AND i.transcribe_status = 'done'"
                + "    AND i.transcript_summary IS NOT NULL AND i.transcript_summary <> ''"
                + ") ranked WHERE rn <= :cap ORDER BY chunk_id ASC, rn ASC";
        return namedJdbc.query(sql, new MapSqlParameterSource("doc", documentId).addValue("cap", cap),
                (rs, n) -> {
                    long imageId = rs.getLong("image_id");
                    return new LinkedImageView(
                            rs.getLong("chunk_id"), imageId,
                            rs.getString("anchor_heading"), rs.getString("summary"),
                            rs.getDouble("confidence"), rs.getString("channel"),
                            viewUrlOrNull(imageId));
                });
    }

    @Override
    public long countOutboundCrossDocLinks(long documentId) {
        // Outbound shape: the asset join pins picture ownership to this
        // document while the ledger row belongs to the linked-into document.
        // Only 'linked' counts — a pending row injects no digest, so it
        // creates no duplication; the booking thresholds stay single-sourced
        // in the booking door, this counter reads the ledger state only.
        Long value = namedJdbc.queryForObject(
                "SELECT COUNT(*) FROM tp_document_image_link l"
                        + " JOIN tp_document_image i ON i.id = l.image_id"
                        + " WHERE i.document_id = :doc AND l.document_id <> :doc"
                        + "   AND l.status = 'linked'",
                new MapSqlParameterSource("doc", documentId), Long.class);
        return value == null ? 0L : value;
    }

    @Override
    public List<LinkedImageView> digestsByRequirementAnchors(long requirementId, int topK) {
        int cap = topK <= 0 ? DEFAULT_IMAGE_DIGEST_TOPK : Math.min(topK, 10);
        java.util.TreeSet<Long> cited = new java.util.TreeSet<>();
        java.util.TreeSet<Long> anchorChunks = new java.util.TreeSet<>();
        namedJdbc.query("SELECT source_anchor::text AS anchor FROM tp_requirement WHERE id = :rid",
                new MapSqlParameterSource("rid", requirementId),
                (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                        readAnchorUnion(rs.getString("anchor"), cited, anchorChunks));
        if (cited.isEmpty() && anchorChunks.isEmpty()) {
            return List.of();
        }
        List<LinkedImageView> cards = new java.util.ArrayList<>();
        // Cited branch keeps its exact legacy shape: same asset filter, same
        // ascending id order, confidence 1.0 on the anchor channel.
        if (!cited.isEmpty()) {
            cards.addAll(namedJdbc.query(
                    "SELECT i.id, i.anchor_heading, " + SUMMARY_EXPR + " AS summary"
                            + " FROM tp_document_image i"
                            + " WHERE i.id IN (:ids) AND i.transcribe_status = 'done'"
                            + "   AND i.transcript_summary IS NOT NULL AND i.transcript_summary <> ''"
                            + " ORDER BY i.id ASC LIMIT :cap",
                    new MapSqlParameterSource("ids", List.copyOf(cited)).addValue("cap", cap),
                    (rs, n) -> {
                        long imageId = rs.getLong("id");
                        return new LinkedImageView(0L, imageId,
                                rs.getString("anchor_heading"), rs.getString("summary"),
                                1.0, CHANNEL_ANCHOR, viewUrlOrNull(imageId));
                    }));
        }
        // Union branch: pictures whose ledger row took effect
        // on any anchor chunk — including every contributing document of a
        // joint anchors[] anchor, so a cross-document external picture
        // attached through the cross-document booking door reaches the model context here. One
        // best-ranked row per chunk, confidence descending then id ascending;
        // a cited picture never produces a second card.
        if (cards.size() < cap && !anchorChunks.isEmpty()) {
            List<LinkedImageView> linked = namedJdbc.query(
                    "SELECT chunk_id, image_id, anchor_heading, summary, confidence, channel FROM ("
                            + " SELECT l.chunk_id, i.id AS image_id, i.anchor_heading,"
                            + "        " + SUMMARY_EXPR + " AS summary, l.confidence, l.channel,"
                            + "        ROW_NUMBER() OVER (PARTITION BY l.chunk_id"
                            + "            ORDER BY l.confidence DESC, l.id ASC) AS rn"
                            + "   FROM tp_document_image_link l"
                            + "   JOIN tp_document_image i ON i.id = l.image_id"
                            + "  WHERE l.chunk_id IN (:chunks) AND l.status = 'linked'"
                            + "    AND i.transcribe_status = 'done'"
                            + "    AND i.transcript_summary IS NOT NULL AND i.transcript_summary <> ''"
                            + ") ranked WHERE rn = 1 ORDER BY confidence DESC, image_id ASC",
                    new MapSqlParameterSource("chunks", List.copyOf(anchorChunks)),
                    (rs, n) -> {
                        long imageId = rs.getLong("image_id");
                        return new LinkedImageView(rs.getLong("chunk_id"), imageId,
                                rs.getString("anchor_heading"), rs.getString("summary"),
                                rs.getDouble("confidence"), rs.getString("channel"),
                                viewUrlOrNull(imageId));
                    });
            for (LinkedImageView card : linked) {
                if (cards.size() >= cap) {
                    break;
                }
                if (!cited.contains(card.imageId())) {
                    cards.add(card);
                }
            }
        }
        return cards;
    }

    @Override
    public List<LinkedImageView> cardsByIds(List<Long> imageIds) {
        if (imageIds == null || imageIds.isEmpty()) {
            return List.of();
        }
        return namedJdbc.query(
                "SELECT i.id AS image_id, i.anchor_heading, " + SUMMARY_EXPR + " AS summary,"
                        + " COALESCE(b.chunk_id, 0) AS chunk_id,"
                        + " COALESCE(b.confidence, 1.0) AS confidence,"
                        + " COALESCE(b.channel, 'citation') AS channel"
                        + " FROM tp_document_image i"
                        + " LEFT JOIN LATERAL ("
                        + "   SELECT l.chunk_id, l.confidence, l.channel"
                        + "     FROM tp_document_image_link l"
                        + "    WHERE l.image_id = i.id AND l.status = 'linked'"
                        + "    ORDER BY l.confidence DESC, l.id ASC LIMIT 1) b ON TRUE"
                        + " WHERE i.id IN (:ids) AND i.transcribe_status = 'done'"
                        + "   AND i.transcript_summary IS NOT NULL AND i.transcript_summary <> ''"
                        + " ORDER BY i.id ASC",
                new MapSqlParameterSource("ids", imageIds),
                (rs, n) -> new LinkedImageView(rs.getLong("chunk_id"), rs.getLong("image_id"),
                        rs.getString("anchor_heading"), rs.getString("summary"),
                        rs.getDouble("confidence"), rs.getString("channel"), null));
    }

    @Override
    public List<LinkedImageView> linkedCardsByProject(long projectId) {
        // Ids first, then the one card read (cardsByIds keeps the effective
        // link rule and the row shape single-source, R40): only pictures
        // with an effective 'linked' row against this project's documents
        // qualify for the save-door identifier fallback.
        List<Long> linkedImageIds = namedJdbc.queryForList(
                "SELECT DISTINCT l.image_id FROM tp_document_image_link l"
                        + " JOIN tp_document d ON d.id = l.document_id"
                        + " WHERE d.project_id = :pid AND l.status = 'linked'",
                new MapSqlParameterSource("pid", projectId), Long.class);
        return cardsByIds(linkedImageIds);
    }

    /**
     * imageIds and chunk ids of one anchor JSONB. The chunk collection
     * mirrors the read-side normalisation of the requirement anchor record
     * (core RequirementSourceAnchor.effectiveSources — single source of the
     * rule, restated here only for the raw JSONB shape this door reads):
     * joint anchors[] entries contribute their own chunk ids, a legacy
     * single-source anchor contributes the top-level chunkIds.
     * Blank/malformed JSON degrades to empty sets, exactly like the picture
     * citation read before — a corrupt anchor never breaks this door.
     */
    private static void readAnchorUnion(String raw, java.util.TreeSet<Long> cited,
                                        java.util.TreeSet<Long> chunks) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode node = ANCHOR_MAPPER.readTree(raw);
            collectIds(node.path("imageIds"), cited);
            collectIds(node.path("chunkIds"), chunks);
            for (com.fasterxml.jackson.databind.JsonNode entry : node.path("anchors")) {
                collectIds(entry.path("chunkIds"), chunks);
            }
        } catch (Exception malformed) {
            // corrupt anchor JSON: no cards, no exception out of the door
        }
    }

    private static void collectIds(com.fasterxml.jackson.databind.JsonNode array,
                                   java.util.TreeSet<Long> sink) {
        if (!array.isArray()) {
            return;
        }
        array.forEach(id -> {
            if (id.isNumber() || id.isTextual()) {
                sink.add(id.asLong());
            }
        });
    }

    /**
     * Asset view url of one picture through the single asset-view read channel
     * (DocumentService.grantImageAssetViewUrl). Fail-soft per card: a
     * missing stored object yields null plus a WARN — the digest door never
     * breaks a generation round over one unsigned picture.
     */
    private String viewUrlOrNull(long imageId) {
        try {
            return documentService.grantImageAssetViewUrl(imageId);
        } catch (RuntimeException unsigned) {
            log.warn("asset view url unavailable for image {} (card serves without url)",
                    imageId);
            return null;
        }
    }
}
