package com.sixbean.testpike.core.document.domain.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.mq.AiDocExtractMessage;
import com.sixbean.testpike.common.mq.AiKbIngestMessage;
import com.sixbean.testpike.core.document.api.dto.ConfirmExtractionResult;
import com.sixbean.testpike.core.document.api.dto.ExtractionDisposition;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.document.api.dto.ExtractionEventRow;
import com.sixbean.testpike.core.document.api.dto.ExtractionGapRow;
import com.sixbean.testpike.core.document.api.dto.ExtractionFidelityRow;
import com.sixbean.testpike.core.document.api.dto.ExtractionItem;
import com.sixbean.testpike.core.document.api.dto.ExtractionPreview;
import com.sixbean.testpike.core.document.api.dto.ExtractionStageRow;
import com.sixbean.testpike.core.document.domain.component.DocumentExtractState;
import com.sixbean.testpike.core.document.domain.component.ExtractionPreviewDerived;
import com.sixbean.testpike.core.document.domain.component.ExtractionPreviewDerivedCache;
import com.sixbean.testpike.core.document.domain.component.RequirementMergeCandidates;
import com.sixbean.testpike.core.document.domain.component.ExtractionDispatch;
import com.sixbean.testpike.core.document.domain.component.ExtractionSourceId;
import com.sixbean.testpike.core.document.domain.service.DocumentExtractionService;
import com.sixbean.testpike.core.document.domain.service.DocumentService;
import com.sixbean.testpike.core.document.domain.service.ExtractionUpdateProposalService;
import com.sixbean.testpike.core.events.domain.service.AiGenPublisher;
import com.sixbean.testpike.core.requirement.api.dto.RequirementCreateInput;
import com.sixbean.testpike.core.requirement.domain.service.RequirementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;


@Service
public class DocumentExtractionServiceImpl implements DocumentExtractionService {

    private static final Logger log = LoggerFactory.getLogger(DocumentExtractionServiceImpl.class);

    
    private static final int STATUS_PARSE_OK = 1;
    
    private static final int STATUS_EXTRACTING = 3;
    
    private static final int STATUS_EXTRACTED = 4;

    private static final int MAX_PREVIEW_SIZE = 200;

    /** Cap on merge-candidate groups echoed by one preview (whole generation). */
    private static final int MAX_MERGE_CANDIDATE_GROUPS = 50;

    /** Rule similarity cut shared with the extraction grouping plane. */
    static final String KEY_MERGE_SIMILARITY_THRESHOLD = "ai.doc.merge-similarity-threshold";

    /** Factory cut of the rule similarity; failures fall closed here. */
    static final double DEFAULT_MERGE_SIMILARITY_THRESHOLD = 0.90;

    /** ③: reason stamped on the row when the user cancels explicitly. */
    static final String CANCEL_ERROR_TEXT = "已手动取消本轮提取任务，可随时重新发起提取";

    /** Governance key: dimension suggestions on the extraction preview; factory
     *  default on, hot-reloaded, see {@code dimensionSuggestEnabled}. */
    public static final String KEY_DIMENSION_SUGGEST = "ai.doc.dimension-suggest";

    /** Coverage-ledger step titles are written by the extraction door as a fixed
     * CJK block marker followed by the chunk row id; this parses the id back out. */
    private static final java.util.regex.Pattern GAP_STEP_TITLE =
            java.util.regex.Pattern.compile("^块#(\\d+)$");

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RequirementService requirementService;
    private final AiGenPublisher aiGenPublisher;
    private final DocumentService documentService;
    private final com.sixbean.testpike.core.common.component.dedup.DedupGate dedupGate;
    private final ExtractionUpdateProposalService updateProposalService;
    private final com.sixbean.testpike.core.config.domain.service.ConfigService configService;
    private final com.sixbean.testpike.core.document.domain.component.DocDimensionSuggester dimensionSuggester;
    private final com.sixbean.testpike.core.behavior.domain.component.BehaviorOutcomeIntake outcomeIntake;
    private final com.sixbean.testpike.core.document.domain.component.DocumentExtractConsumeLockProbe lockProbe;
    /** Shared cursor-window door of the process event ledger ( S4 segment
 * B, R40 single source; the doc face only resolves the run token). */
    private final com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader
            taskEventWindowReader;
    /** Cached derived preview values: suggestions, asset-layer count, merge groups. */
    private final com.sixbean.testpike.core.document.domain.component.ExtractionPreviewDerivedCache
            previewDerivedCache;

    public DocumentExtractionServiceImpl(JdbcTemplate jdbcTemplate,
                                         ObjectMapper objectMapper,
                                         RequirementService requirementService,
                                         AiGenPublisher aiGenPublisher,
                                         @Lazy DocumentService documentService,
                                         com.sixbean.testpike.core.common.component.dedup.DedupGate dedupGate,
                                         ExtractionUpdateProposalService updateProposalService,
                                         com.sixbean.testpike.core.config.domain.service.ConfigService configService,
                                         com.sixbean.testpike.core.document.domain.component.DocDimensionSuggester dimensionSuggester,
                                         com.sixbean.testpike.core.behavior.domain.component.BehaviorOutcomeIntake outcomeIntake,
                                         com.sixbean.testpike.core.document.domain.component.DocumentExtractConsumeLockProbe lockProbe,
                                         com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader taskEventWindowReader,
                                         com.sixbean.testpike.core.document.domain.component.ExtractionPreviewDerivedCache previewDerivedCache) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.requirementService = requirementService;
        this.aiGenPublisher = aiGenPublisher;
        this.documentService = documentService;
        this.dedupGate = dedupGate;
        this.updateProposalService = updateProposalService;
        this.configService = configService;
        this.dimensionSuggester = dimensionSuggester;
        this.outcomeIntake = outcomeIntake;
        this.lockProbe = lockProbe;
        this.taskEventWindowReader = taskEventWindowReader;
        this.previewDerivedCache = previewDerivedCache;
    }


    @Override
    public DocumentInfo extract(long operatorId, long documentId, String modelHint) {
        return extract(operatorId, documentId, modelHint, null, false);
    }

    @Override
    public DocumentInfo extract(long operatorId, long documentId, String modelHint,
                                String dimensionHint) {
        return extract(operatorId, documentId, modelHint, dimensionHint, false);
    }

    @Override
    public DocumentInfo extract(long operatorId, long documentId, String modelHint,
                                String dimensionHint, boolean preempt) {
        return extract(operatorId, documentId, modelHint, dimensionHint, preempt, null);
    }

    @Override
    public DocumentInfo extract(long operatorId, long documentId, String modelHint,
                                String dimensionHint, boolean preempt,
                                java.util.List<Long> chunkIds) {
        // the hint arrives from the preview dimension chip and
        // must be one of the suggester's closed vocabulary names — a crafted
        // body value may never smuggle arbitrary text into the LLM prompt.
        // Rejected before markExtracting so the row never drifts into status 3.
        String hint = dimensionHint == null || dimensionHint.isBlank()
                ? null : dimensionHint.trim();
        if (hint != null && !dimensionSuggester.isKnown(hint)) {
            throw new ServiceException("补充提取维度不合法（仅支持："
                            + String.join("、", dimensionSuggester.knownDimensions()) + "）——"
                            + "请在「提取预览」的维度建议中点选其一后重新发起",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.extraction.dimension_invalid", String.join("、", dimensionSuggester.knownDimensions()));
        }
        // segment B: the directed-supplement whitelist is closed here —
        // every id must be a chunk row OF this document, and the check runs
        // before markExtracting so a rejected click leaves zero status drift
        // (the preview keeps showing the previous run, not a stuck 3).
        java.util.List<Long> whitelist = chunkIds == null || chunkIds.isEmpty()
                ? null : java.util.List.copyOf(chunkIds);
        if (whitelist != null) {
            assertChunksBelongToDocument(documentId, whitelist);
        }
        ExtractionDispatch dispatch = markExtracting(documentId, preempt);
        publishExtractOrRollback(documentId, dispatch, operatorId, modelHint, hint, whitelist, null);
        return documentService.get(documentId);
    }

    /**
     * Joint dispatch (document-set extraction). The run rides the existing
     * status machine on the main document — the member with the lowest row
     * id, which fixes the set's document order — and the message additionally
     * carries the set id so the consumer folds every member's chunks into one
     * Map-round input. Verdicts first, status later: a missing set, an empty
     * set, a member that was never parsed or a member switched off for
     * extraction each reject naming the offender and the entry door, and no
     * row moves before every verdict passes.
     */
    @Override
    public DocumentInfo extractSet(long operatorId, long setId, String modelHint) {
        Integer setExists = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_doc_set WHERE id = ?", Integer.class, setId);
        if (setExists == null || setExists == 0) {
            throw new ServiceException("文档集 #" + setId + " 不存在（可能已被删除），无法发起联合提取；"
                            + "请在「文档集」页面重新选择有效文档集后再发起",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.extraction.set_not_found", setId);
        }
        java.util.List<java.util.Map<String, Object>> members = jdbcTemplate.queryForList(
                "SELECT id, name, status, use_for_extraction FROM tp_document "
                        + "WHERE set_id = ? ORDER BY id", setId);
        if (members.isEmpty()) {
            throw new ServiceException("文档集 #" + setId + " 内还没有文档，无法发起联合提取；"
                            + "请先在「文档集」页面把本项目的文档归入该集后再发起",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.extraction.set_empty", setId);
        }
        for (java.util.Map<String, Object> member : members) {
            int status = ((Number) member.get("status")).intValue();
            if (status != STATUS_PARSE_OK && status != STATUS_EXTRACTING && status != STATUS_EXTRACTED) {
                throw new ServiceException("文档《" + member.get("name") + "》（编号 " + member.get("id")
                                + "）尚未解析成功，联合提取要求集内每份文档都已解析；"
                                + "请在「文档列表」等待该文档解析完成或重新上传后再发起",
                        BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.set_member_unparsed", member.get("name"), member.get("id"));
            }
            if (Boolean.FALSE.equals(member.get("use_for_extraction"))) {
                throw new ServiceException("文档《" + member.get("name") + "》（编号 " + member.get("id")
                                + "）的「参与需求提取」开关已关闭，联合提取会缺它的内容；"
                                + "请在文档列表的用途开关中打开后重试",
                        BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.set_member_switch_off", member.get("name"), member.get("id"));
            }
        }
        long mainDocumentId = ((Number) members.get(0).get("id")).longValue();
        ExtractionDispatch dispatch = markExtracting(mainDocumentId, false);
        publishExtractOrRollback(mainDocumentId, dispatch, operatorId, modelHint, null, null, setId);
        return documentService.get(mainDocumentId);
    }

    /**
     * Shared publish channel of both dispatch doors (R40 single source): one
     * message shape, one rollback. A broker failure never leaves the row
     * stuck in "extracting" — the status is pushed back and the click gets
     * the human retry message.
     */
    private void publishExtractOrRollback(long documentId, ExtractionDispatch dispatch,
                                          long operatorId, String modelHint, String dimensionHint,
                                          java.util.List<Long> chunkIds, Long setId) {
        try {
            aiGenPublisher.publishExtract(new AiDocExtractMessage(
                    documentId, dispatch.projectId(), operatorId, modelHint,
                    dispatch.extractToken(), dimensionHint, chunkIds, setId));
        } catch (RuntimeException e) {
            log.warn("F2 extraction dispatch failed, status rolled back for retry: docId={} err={}",
                    documentId, e.toString());
            jdbcTemplate.update("UPDATE tp_document SET status=?, updated_at=now() "
                    + "WHERE id=? AND status=?", STATUS_PARSE_OK, documentId, STATUS_EXTRACTING);
            throw new ServiceException("提取任务提交失败（消息服务异常），请稍后在「提取预览」重新发起提取",
                    BizErrorCode.STATE_MACHINE_REJECT, e).withMessageKey("document.extraction.dispatch_failed");
        }
    }

    /**
 * Chunk-ownership door of the directed supplement : the
 * message alone (error-guidance posture, R63).
 */
    private void assertChunksBelongToDocument(long documentId, java.util.List<Long> chunkIds) {
        java.util.Set<Long> owned = new java.util.HashSet<>(jdbcTemplate.queryForList(
                "SELECT id FROM tp_document_chunk WHERE document_id = ?", Long.class, documentId));
        java.util.List<Long> foreign = chunkIds.stream()
                .filter(id -> id == null || !owned.contains(id))
                .toList();
        if (!foreign.isEmpty()) {
            throw new ServiceException("分块 " + foreign + " 不属于该文档（可能已被重新解析），"
                            + "无法定向补提；请在「提取预览」重新打开最新分块后再发起补提",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("document.extraction.chunk_foreign", foreign);
        }
    }

    
    private ExtractionDispatch markExtracting(long documentId, boolean preempt) {
        int status = lockStatus(documentId);
        if (status == STATUS_EXTRACTING) {
            // ②: the heartbeat probe separates "previous generation still
            // running" from "dead dispatch residue". Live + no preempt flag = a
            // human rejection naming the preemption consequence; with the flag =
            // admit and write the fresh token (the old run self-aborts at its
            // ai-service generation seams, and its writebacks stay 409-guarded
            // as double insurance).
            // ①: no live heartbeat = the previous consumer is gone
            // (crashed/restarted before stamping, or its lease expired) — the
            // click is admitted ON THE SPOT with a fresh token instead of
            // making the user wait for the stall sweeper. The old generation,
            // if anything is still in flight, self-aborts at the seams,
            // so admission here never burns two generations.
            if (lockProbe.liveGenerationRunning(documentId) && !preempt) {
                throw new ServiceException("上一轮需求点提取仍在执行，本次继续将抢占并自动中止上一轮；"
                                + "确认抢占请携带抢占标志在「文档列表」重新提交提取，否则请等待本轮完成（进展可在「生成任务进度」查看）",
                        BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.previous_round_running");
            }
        }
        // /: status 3 reaches the UPDATE only as a preempt of a live
        // generation or as fast admission of dead residue — every other
        // non-parsed state keeps the honest rejection below.
        if (status != STATUS_PARSE_OK && status != STATUS_EXTRACTED
                && status != STATUS_EXTRACTING) {
            throw new ServiceException("文档尚未解析成功，无法提取需求点，请在「文档列表」等待解析完成或重新上传文档后再发起提取",
                    BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.not_parsed");
        }
        // Usage-switch routing: a document switched off for requirement
        // extraction is rejected here — before the status UPDATE, so the row
        // never drifts into the extracting state.
        java.util.Map<String, Object> routing = jdbcTemplate.queryForMap(
                "SELECT project_id, use_for_extraction FROM tp_document WHERE id=?", documentId);
        if (Boolean.FALSE.equals(routing.get("use_for_extraction"))) {
            throw new ServiceException("该文档的「参与需求提取」开关已关闭，无法发起需求点提取；"
                    + "请在文档列表的用途开关中打开后重试",
                    BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.switch_off");
        }
        Long projectId = routing.get("project_id") instanceof Number number
                ? number.longValue() : null;
        String extractToken = UUID.randomUUID().toString();
        // /: status IN adds 3 — a preempted live generation and a
        // fast-admitted dead residue both re-tokenize here. The row is
        // FOR UPDATE-locked, so no concurrent state drift.
        int updated = jdbcTemplate.update("UPDATE tp_document SET status=?, extract_error=NULL, "
                        + "extract_token=?, updated_at=now() WHERE id=? AND status IN (?,?,?)",
                STATUS_EXTRACTING, extractToken, documentId,
                STATUS_PARSE_OK, STATUS_EXTRACTED, STATUS_EXTRACTING);
        if (updated == 0) {
            throw new ServiceException("该文档的需求点提取正在进行中，请在「文档列表」查看该行状态并在完成后重新发起；"
                    + "若完成后横幅提示有分块未产生需求点，点分块号用「补提此块」定向补提",
                    BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.already_running");
        }
        return new ExtractionDispatch(projectId, extractToken);
    }

    /**
 * ④: current extraction-generation token of the document (consumed by
 * the ai-service generation self-check endpoint). Single SQL path = {@code
 * loadState} — no second query; a missing document throws the loadState human
 * message.
 */
    @Override
    public String currentExtractToken(long documentId) {
        return loadState(documentId).extractToken();
    }

    /**
 * ③: explicit cancel. Rotates the generation token FIRST-class in
 * the same conditional UPDATE that settles the row (status=3 re-asserted
 * in WHERE — a writeback landing between the FOR UPDATE read and this
 * statement means the run already settled, so cancel honestly rejects
 * instead of clobbering). After rotation the in-flight ai-service run
 * self-aborts at its generation seams and any late result/failed push is
 * 409-guarded, which is exactly what {@code cancelledGenerationWriteback-
 * IsRejectedByGuard} pins.
 */
    @Override
    public DocumentInfo cancelExtraction(long operatorId, long documentId) {
        int status = lockStatus(documentId);
        if (status != STATUS_EXTRACTING) {
            throw new ServiceException("该文档当前没有进行中的提取任务，无需取消提取；任务历史可在「生成任务进度」查看",
                    BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.cancel_no_task");
        }
        int updated = jdbcTemplate.update(
                "UPDATE tp_document SET status=?, extract_error=?, extract_token=?, "
                        + "updated_at=now() WHERE id=? AND status=?",
                STATUS_PARSE_OK, CANCEL_ERROR_TEXT, UUID.randomUUID().toString(),
                documentId, STATUS_EXTRACTING);
        if (updated == 0) {
            throw new ServiceException("该提取任务刚刚已完成或状态已变化，本次取消未生效，请刷新「文档列表」查看最新提取结果",
                    BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.cancel_state_changed");
        }
        log.info("F2 extraction explicitly cancelled by the user: docId={} operatorId={}", documentId, operatorId);
        return documentService.get(documentId);
    }


    @Override
    public ExtractionPreview extraction(long documentId, int page, int size) {
        DocumentExtractState state = loadState(documentId);
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), MAX_PREVIEW_SIZE);
        List<ExtractionItem> items = readExtractionJson(state.extractionJson());
        int from = Math.min((safePage - 1) * safeSize, items.size());
        int to = Math.min(from + safeSize, items.size());
        // segment A: the ledger's own per-chunk reasons travel with
        // the ids — one parse, ids derived from the rows (no second list).
        List<ExtractionGapRow> gapRows = readPendingGapRows(documentId, state.extractToken());
        List<Long> gapIds = gapRows.stream().map(ExtractionGapRow::chunkId).sorted().toList();
        // stage face of the live run (empty + null activity
        // when nothing has landed — legacy consumers see the old shape).
        List<ExtractionStageRow> stages = readStageLedger(documentId, state.extractToken());
        // fidelity ledger echo of the CURRENT generation
        // (null before the run lands its row — never a fabricated number).
        ExtractionFidelityRow fidelity = readFidelityLedger(documentId, state.extractToken());
        // Derived walk (suggestions, asset-layer count, merge groups) runs
        // over ALL items, so it is served from the generation keyed cache
        // instead of being repeated on every preview poll.
        ExtractionPreviewDerived derived = previewDerived(documentId, state.extractToken(), items);
        return new ExtractionPreview(documentId, state.status(), state.extractError(),
                safePage, safeSize, items.size(), items.subList(from, to),
                reviewFlagThreshold(), gapRows.size(), gapIds, derived.dimensionSuggestions(),
                stages, lastActivityAt(stages, documentId, state.extractToken()),
                fidelity, gapRows, state.transcribeRoute(), derived.assetLayerCandidates(),
                derived.mergeGroups());
    }

    /**
     * Derived values of one preview, computed under a cache key that covers
     * the document, the generation token, the content fingerprint and the
     * configuration knobs. The knobs are part of the key so a hot config
     * change (suggestion switch or the similarity threshold) takes
     * effect on the next request instead of waiting for the entry to expire.
     */
    private ExtractionPreviewDerived previewDerived(long documentId, String extractToken,
                                                    List<ExtractionItem> items) {
        boolean dimensionOn = dimensionSuggestEnabled();
        double threshold = mergeSimilarityThreshold();
        String knobs = (dimensionOn ? "dim-on" : "dim-off")
                + "|merge=on:" + threshold;
        return previewDerivedCache.get(documentId, extractToken,
                ExtractionPreviewDerivedCache.fingerprintOf(items),
                knobs,
                () -> new ExtractionPreviewDerived(
                        dimensionOn ? dimensionSuggestions(items) : List.of(),
                        countAssetLayerCandidates(items),
                        RequirementMergeCandidates.groups(items, threshold,
                                MAX_MERGE_CANDIDATE_GROUPS)));
    }

    /**
     * Near-duplicate merge candidates of this whole generation are always
     * offered (see {@link RequirementMergeCandidates}): the clustering is
     * candidate-only and never drops a row, so there is no weaker posture to
     * park to — exact-title repeats are already folded by the retry merge.
     */
    private double mergeSimilarityThreshold() {
        return com.sixbean.testpike.common.util.TitleIdempotentMerge.parseThreshold(
                configService.getValue(KEY_MERGE_SIMILARITY_THRESHOLD, "0.90"),
                DEFAULT_MERGE_SIMILARITY_THRESHOLD);
    }

    /**
 * Rows of one generation that read as asset-layer material (element anchor,
 * field definition, document meta) per the shared shape judge. Single source
 * for both the extraction run (observation log) and the preview echo, so the
 * two can never drift apart. Candidates only: the caller never drops a row.
 */
    private static int countAssetLayerCandidates(List<ExtractionItem> items) {
        int candidates = 0;
        for (ExtractionItem item : items) {
            if (com.sixbean.testpike.common.util.RequirementItemShape.isAssetLayer(
                    com.sixbean.testpike.common.util.RequirementItemShape.classify(
                            item.title(), item.acceptanceCriteria(), item.chapter()))) {
                candidates++;
            }
        }
        return candidates;
    }

    /**
 * Fidelity ledger row of the current generation . The row
 * is written by ai-service through its own door at run completion; this
 * face is a read-only echo keyed by the live generation token (a rotated
 * run can never replay the previous generation's account) — an absent row
 * honestly answers null and an unreachable door never fails the preview
 * call, same fail-soft posture as the stage/coverage echoes.
 */
    private ExtractionFidelityRow readFidelityLedger(long documentId, String extractToken) {
        if (!hasText(extractToken)) {
            return null;
        }
        try {
            List<ExtractionFidelityRow> rows = jdbcTemplate.query(
                    "SELECT chunk_count, node_count, injected_tokens, source_tokens,"
                            + " retention_percent, distinct_chapters, item_count,"
                            + " anchored_item_count, anchor_rate_percent, estimate_tokens,"
                            + " usage_prompt_tokens, est_drift_percent,"
                            + " plain_json_tokens_per_item, billed_tokens_per_item,"
                            + " summary_calls, reconcile_calls"
                            + " FROM tp_doc_extract_fidelity"
                            + " WHERE ref_id=? AND run_id=?",
                    (rs, i) -> new ExtractionFidelityRow(
                            rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4),
                            rs.getDouble(5), rs.getInt(6), rs.getInt(7), rs.getInt(8),
                            rs.getDouble(9), rs.getInt(10), rs.getInt(11), rs.getDouble(12),
                            rs.getInt(13), rs.getInt(14), rs.getInt(15), rs.getInt(16)),
                    documentId, extractToken);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (RuntimeException doorDown) {
            log.warn("extraction fidelity ledger unreadable, the preview continues without it: docId={} reason={}",
                    documentId, doorDown.getMessage());
            return null;
        }
    }

    /**
 * Stage ledger rows of the current generation in landing order (
 * . Read-only echo through the same door posture as the coverage
 * ledger: an unreachable door honestly answers "no stages", never fails
 * the preview call.
 */
    private List<ExtractionStageRow> readStageLedger(long documentId, String extractToken) {
        if (!hasText(extractToken)) {
            return List.of();
        }
        try {
            return jdbcTemplate.query("SELECT stage_code, stage_label,"
                            + " to_char(updated_at, 'YYYY-MM-DD\"T\"HH24:MI:SS') AS landed_at"
                            + " FROM tp_doc_extract_stage"
                            + " WHERE document_id=? AND extract_token=? ORDER BY id",
                    (rs, i) -> new ExtractionStageRow(rs.getString(1), rs.getString(2),
                            rs.getString(3)),
                    documentId, extractToken);
        } catch (RuntimeException doorDown) {
            log.warn("extraction stage ledger unreadable, the preview continues without stages: docId={} reason={}",
                    documentId, doorDown.getMessage());
            return List.of();
        }
    }

    /**
 * Process event tail window of the current generation .
 * The ledger itself is written by ai-service through its own door; this
 * face is a read-only echo keyed by the live generation token (a rotated
 * run can never replay the previous generation's steps). Since S4
 * segment B the cursor window is served by the shared window door — the
 * script-generation tail reads the same ledger through the same contract
 * (R40 single source), so the SQL and the window clamp live there once.
 */
    @Override
    public List<ExtractionEventRow> extractionEvents(long documentId, long cursor, Integer limit) {
        return extractionEvents(documentId, cursor, limit, null);
    }

    @Override
    public List<ExtractionEventRow> extractionEvents(long documentId, long cursor,
                                                     Integer limit, String runToken) {
        // loadState keeps the unknown/deleted-document refusal on every
        // posture. An explicit run token replays that historical run; an
        // absent one resolves to the current generation exactly as before.
        String liveToken = loadState(documentId).extractToken();
        String extractToken = hasText(runToken) ? runToken : liveToken;
        if (!hasText(extractToken)) {
            return List.of();
        }
        return taskEventWindowReader.since(EVENT_JOB_KIND_DOC_EXTRACT,
                        String.valueOf(documentId), extractToken, cursor, limit)
                .stream()
                .map(row -> new ExtractionEventRow(row.cursor(), row.level(),
                        row.summary(), row.detail(), row.landedAt()))
                .toList();
    }

    @Override
    public List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow> extractionRuns(
            long documentId, Integer limit) {
        // Unknown or deleted documents refuse before the event ledger is
        // read (same door posture as the batch run-history reference).
        loadState(documentId);
        return taskEventWindowReader.runs(EVENT_JOB_KIND_DOC_EXTRACT,
                String.valueOf(documentId), limit);
    }

    /** Kind token of the doc-extract pipeline inside tp_ai_task_event
     *  (mirror of the ai-service writer door). */
    private static final String EVENT_JOB_KIND_DOC_EXTRACT = "doc-extract";

    /** Kind token of the channel-B spec extraction inside tp_ai_task_event
 * . */
    private static final String EVENT_JOB_KIND_SPEC_EXTRACT = "spec-extract";

    /**
 * segment C1: tail window of the newest channel-B spec-extraction
 * attempt for a document. The run token lives only inside the ledger
 * (channel B keeps no task-state row), so the shared door resolves the
 * latest run and slices its window; every other face (row shape, clamp,
 * fail-soft) rides the same single source as {@link #extractionEvents}.
 */
    @Override
    public List<ExtractionEventRow> specExtractionEvents(long documentId, long cursor,
                                                         Integer limit) {
        return specExtractionEvents(documentId, cursor, limit, null);
    }

    @Override
    public List<ExtractionEventRow> specExtractionEvents(long documentId, long cursor,
                                                         Integer limit, String runToken) {
        // Channel B keeps no task-state row, so there is nothing to refuse
        // on here beyond the ledger's own fail-soft contract: an explicit
        // token replays that historical attempt, an absent one resolves the
        // newest attempt from the ledger exactly as before (zero drift).
        var window = hasText(runToken)
                ? taskEventWindowReader.since(EVENT_JOB_KIND_SPEC_EXTRACT,
                        String.valueOf(documentId), runToken, cursor, limit)
                : taskEventWindowReader.sinceLatestRun(EVENT_JOB_KIND_SPEC_EXTRACT,
                        String.valueOf(documentId), cursor, limit);
        return window.stream()
                .map(row -> new ExtractionEventRow(row.cursor(), row.level(),
                        row.summary(), row.detail(), row.landedAt()))
                .toList();
    }

    @Override
    public List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow> specExtractionRuns(
            long documentId, Integer limit) {
        // Shared run-history reader (R40 single source): same aggregation,
        // clamp and fail-soft posture as every other revisit door.
        return taskEventWindowReader.runs(EVENT_JOB_KIND_SPEC_EXTRACT,
                String.valueOf(documentId), limit);
    }

    /** Kind token of the image-document transcription pipeline inside
     *  tp_ai_task_event (mirror of the ai-service writer door). */
    private static final String EVENT_JOB_KIND_DOC_IMAGE_PARSE = "doc-image-parse";

    @Override
    public List<ExtractionEventRow> imageParseEvents(long documentId, long cursor,
                                                     Integer limit) {
        return imageParseEvents(documentId, cursor, limit, null);
    }

    @Override
    public List<ExtractionEventRow> imageParseEvents(long documentId, long cursor,
                                                     Integer limit, String runToken) {
        // Image transcription keeps no task-state row holding the parse
        // token, so an absent token resolves the newest attempt from the
        // ledger; an explicit token replays that historical attempt. Row
        // shape, window clamp and fail-soft ride the same single source as
        // the spec tail above.
        var window = hasText(runToken)
                ? taskEventWindowReader.since(EVENT_JOB_KIND_DOC_IMAGE_PARSE,
                        String.valueOf(documentId), runToken, cursor, limit)
                : taskEventWindowReader.sinceLatestRun(EVENT_JOB_KIND_DOC_IMAGE_PARSE,
                        String.valueOf(documentId), cursor, limit);
        return window.stream()
                .map(row -> new ExtractionEventRow(row.cursor(), row.level(),
                        row.summary(), row.detail(), row.landedAt()))
                .toList();
    }

    @Override
    public List<com.sixbean.testpike.core.events.api.dto.TaskEventRunRow> imageParseRuns(
            long documentId, Integer limit) {
        return taskEventWindowReader.runs(EVENT_JOB_KIND_DOC_IMAGE_PARSE,
                String.valueOf(documentId), limit);
    }

    /**
     * Last time anything in this generation's bookkeeping moved: the newest
     * stage landing or a coverage-ledger revision (ISO local strings compare
     * lexicographically); null when neither face has a row — the preview says
     * "no activity recorded" instead of inventing a clock.
     */
    private String lastActivityAt(List<ExtractionStageRow> stages, long documentId,
                                  String extractToken) {
        String latest = null;
        for (ExtractionStageRow stage : stages) {
            if (stage.at() != null && (latest == null || stage.at().compareTo(latest) > 0)) {
                latest = stage.at();
            }
        }
        if (!hasText(extractToken)) {
            return latest;
        }
        try {
            List<String> coverage = jdbcTemplate.queryForList(
                    "SELECT to_char(updated_at, 'YYYY-MM-DD\"T\"HH24:MI:SS') FROM tp_doc_extract_ledger"
                            + " WHERE document_id=? AND extract_token=?",
                    String.class, documentId, extractToken);
            for (String at : coverage) {
                if (at != null && (latest == null || at.compareTo(latest) > 0)) {
                    latest = at;
                }
            }
        } catch (RuntimeException doorDown) {
            log.warn("coverage ledger activity time unreadable, answering from the stage ledger: docId={} reason={}",
                    documentId, doorDown.getMessage());
        }
        return latest;
    }

    /**
     * Dimension suggestions (missing review angles of the extracted list). The
     * switch ai.doc.dimension-suggest ships on (an unreadable or missing value
     * keeps suggestions on — the honest factory posture); only an explicit
     * false/0 closes it. The calculation runs over ALL items, never just the
     * current page, so paging never reshuffles the advice. Suggestions are
     * advice only: the confirm/review human gates are untouched by this field.
     */
    private List<String> dimensionSuggestions(List<ExtractionItem> items) {
        if (!dimensionSuggestEnabled()) {
            return List.of();
        }
        List<String> texts = new ArrayList<>(items.size());
        for (ExtractionItem item : items) {
            texts.add(item.title() + " " + (item.acceptanceCriteria() == null
                    ? "" : item.acceptanceCriteria()));
        }
        return dimensionSuggester.suggest(texts);
    }

    /** Factory-on boolean read: anything but an explicit false/0 stays on. */
    private boolean dimensionSuggestEnabled() {
        String raw = configService.getValue(KEY_DIMENSION_SUGGEST, "true");
        String v = raw == null ? "true" : raw.trim().toLowerCase();
        return !("false".equals(v) || "0".equals(v));
    }

    /**
 * Review-flag threshold echo : the single value source is the
 * hot-updatable config key; a malformed live value degrades to the shipped
 * default instead of poisoning the chip logic in every client.
 */
    private double reviewFlagThreshold() {
        String raw = configService.getValue("ai.doc.review-flag-threshold", "0.7");
        try {
            double parsed = Double.parseDouble(raw == null ? "" : raw.trim());
            return parsed > 0 && parsed <= 1 ? parsed : 0.7;
        } catch (NumberFormatException bad) {
            log.warn("review threshold config unparseable, echoing the shipped default 0.7: raw={}", raw);
            return 0.7;
        }
    }

    /**
 * Pending coverage gaps of the current generation with their own reasons
 * . The step list lives in
 * tp_doc_extract_ledger, written by ai-service through its own door; the
 * preview side stays a read-only echo — an absent ledger (summary-only
 * document or generation) honestly answers "no gaps", broken
 * JSON never fails the preview call (mirrors the store's fail-soft
 * posture), and a chunk row deleted after the run keeps the ledger note
 * while answering null seq/chapter and 0 contentChars — never a
 * fabricated label.
 */
    private List<ExtractionGapRow> readPendingGapRows(long documentId, String extractToken) {
        if (!hasText(extractToken)) {
            return List.of();
        }
        List<String> rows;
        try {
            rows = jdbcTemplate.queryForList(
                    "SELECT steps_json FROM tp_doc_extract_ledger"
                            + " WHERE document_id=? AND extract_token=?",
                    String.class, documentId, extractToken);
        } catch (RuntimeException doorDown) {
            log.warn("extraction coverage ledger unreachable, the preview continues with no gap list: docId={} reason={}",
                    documentId, doorDown.getMessage());
            return List.of();
        }
        if (rows.isEmpty() || !hasText(rows.get(0))) {
            return List.of();
        }
        Map<Long, String[]> pending = new LinkedHashMap<>();
        try {
            List<Map<String, Object>> steps = objectMapper.readValue(
                    rows.get(0), new TypeReference<List<Map<String, Object>>>() {
                    });
            for (Map<String, Object> step : steps) {
                if (!"pending".equals(String.valueOf(step.get("state")))) {
                    continue; // done/skipped/blocked are not un-covered ground
                }
                java.util.regex.Matcher anchor = GAP_STEP_TITLE
                        .matcher(String.valueOf(step.getOrDefault("title", "")));
                if (anchor.matches()) {
                    long chunkId = Long.parseLong(anchor.group(1));
                    pending.putIfAbsent(chunkId, new String[] {
                            step.get("note") == null ? "" : String.valueOf(step.get("note")),
                            step.get("evidence") == null ? "" : String.valueOf(step.get("evidence")),
                    }); // same chunk referenced twice: the first row owns the reason
                }
            }
        } catch (Exception corrupt) {
            log.warn("extraction coverage ledger unparseable, the preview continues with no gap list: docId={} reason={}",
                    documentId, corrupt.toString());
            return List.of();
        }
        List<Long> ids = new ArrayList<>(pending.keySet());
        ids.sort(Long::compareTo);
        if (ids.isEmpty()) {
            return List.of();
        }
        // Ownership probe: a pending step may anchor a chunk id that another
        // document actually holds (mis-booked ledger note). Those rows are
        // dropped entirely — this preview must not offer a re-extract door
        // for a chunk it cannot reach, and its residual count must not
        // advertise one. A chunk id with no row at all (deleted after the
        // run) is NOT foreign: it keeps its note with honest null metadata,
        // so the probe lists present rows and compares owners. A down door
        // keeps every row (fail-soft posture).
        java.util.Map<Long, Long> foreignOwner = new java.util.HashMap<>();
        try {
            String foreignMarks = ids.stream().map(x -> "?")
                    .collect(java.util.stream.Collectors.joining(","));
            for (Map<String, Object> r : jdbcTemplate.queryForList(
                    "SELECT id, document_id FROM tp_document_chunk WHERE id IN (" + foreignMarks + ")",
                    ids.toArray())) {
                long cid = ((Number) r.get("id")).longValue();
                long owner = ((Number) r.get("document_id")).longValue();
                if (owner != documentId) {
                    foreignOwner.put(cid, owner);
                }
            }
            if (!foreignOwner.isEmpty()) {
                log.warn("extraction ledger of document {} carries pending steps anchored on chunks "
                        + "owned by other documents; excluded chunk_id->owner_doc_id: {}",
                        documentId, foreignOwner);
            }
        } catch (RuntimeException probeDoor) {
            log.warn("gap chunk ownership probe unreachable, the preview keeps every reason row: "
                    + "docId={} reason={}", documentId, probeDoor.getMessage());
            foreignOwner.clear();
        }
        ids.removeAll(foreignOwner.keySet());
        if (ids.isEmpty()) {
            return List.of();
        }
        // Chunk metadata comes from tp_document_chunk in one batched read;
        // the door being down never fails the preview (reasons stay, meta
        // honestly null/0 — the same posture as the ledger echo above).
        Map<Long, Object[]> chunkMeta = new java.util.HashMap<>();
        try {
            String marks = ids.stream().map(x -> "?")
                    .collect(java.util.stream.Collectors.joining(","));
            List<Object> args = new ArrayList<>();
            args.add(documentId);
            args.addAll(ids);
            for (Map<String, Object> r : jdbcTemplate.queryForList(
                    "SELECT id, seq, chapter, COALESCE(LENGTH(content),0) AS content_chars"
                            + " FROM tp_document_chunk WHERE document_id=? AND id IN (" + marks + ")",
                    args.toArray())) {
                chunkMeta.put(((Number) r.get("id")).longValue(), new Object[] {
                        r.get("seq"), r.get("chapter"),
                        ((Number) r.get("content_chars")).intValue(),
                });
            }
        } catch (RuntimeException chunkDoor) {
            log.warn("gap chunk metadata unreachable, the reason rows continue without metadata: docId={} reason={}",
                    documentId, chunkDoor.getMessage());
        }
        List<ExtractionGapRow> out = new ArrayList<>();
        for (Long id : ids) {
            String[] reason = pending.get(id);
            Object[] meta = chunkMeta.get(id);
            out.add(new ExtractionGapRow(id,
                    meta == null ? null : (Integer) meta[0],
                    meta == null ? null : (String) meta[1],
                    reason[0], reason[1],
                    meta == null ? 0 : (int) meta[2]));
        }
        return out;
    }


    @Override
    @Transactional
    public ConfirmExtractionResult confirmExtraction(long operatorId, long documentId,
                                                     List<ExtractionItem> selectedItems) {
        return confirmExtraction(operatorId, documentId, selectedItems, null);
    }

    /**
 * Full-store door : enumerate the whole extraction preview
 * server-side and hand it to the very same tri-state confirm transaction,
 * so a paged viewer can never cap the landing. No second copy of the
 * gate logic exists here — dedup cards, idempotent skips and the anchor
 * write-through all come from the delegated door. Repeated replays land
 * nothing new (every item carries its requirement id after the first run).
 */
    @Override
    @Transactional
    public ConfirmExtractionResult confirmAllExtraction(long operatorId, long documentId) {
        DocumentExtractState state = loadState(documentId);
        if (state.status() != STATUS_EXTRACTED) {
            throw new ServiceException("文档尚未完成提取，暂无可入库的需求点，请在「文档列表」先完成需求点提取再入库",
                    BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.confirm_none_to_store");
        }
        return confirmExtraction(operatorId, documentId,
                readExtractionJson(state.extractionJson()), null);
    }

    @Override
    @Transactional
    public ConfirmExtractionResult confirmExtraction(long operatorId, long documentId,
                                                     List<ExtractionItem> selectedItems,
                                                     Map<Long, String> dispositions) {
        lockStatus(documentId);
        DocumentExtractState state = loadState(documentId);
        if (state.status() != STATUS_EXTRACTED) {
            throw new ServiceException("文档尚未完成提取，暂无可确认的需求点预览，请在「文档列表」等待提取完成后打开「提取预览」确认",
                    BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.preview_none_to_confirm");
        }
        List<ExtractionItem> preview = readExtractionJson(state.extractionJson());
        Map<Long, ExtractionItem> byId = new LinkedHashMap<>();
        preview.forEach(i -> byId.put(i.id(), i));

        int created = 0;
        int skipped = 0;
        int drafted = 0;
        int heldAnchorless = 0;
        // one unconditional evidence-anchor gate behind both confirm doors:
        // a preview item whose evidence never resolved to a source chunk may
        // not become a requirement row — the "landed rows keep non-empty
        // chunkIds" contract holds even for previews written before the
        // extraction-side hold-back existed (legacy generations,
        // summary-round rows, direct write-backs).
        // Landed ids travel back to the caller : the frontend
        // pre-fills "generate cases for these points" from this structured
        // list instead of re-deriving ids from the paged preview.
        List<Long> createdRequirementIds = new java.util.ArrayList<>();
        // Picture citations resolve against this document's harvested assets
        // only; the row set is read lazily, once per confirm transaction, and
        // never queried at all when no preview evidence cites a picture.
        java.util.Set<Long> ownedImageIds = null;
        // chunk id -> effectively linked picture assets of this document, read
        // lazily like the owned set. The fusion injector only externalises
        // OVER-BUDGET cards as citable [img#ID] tokens, so an in-budget card
        // leaves nothing for the model to cite and the landed anchor would
        // otherwise never grow the imageIds branch the stage-2 picture plane
        // reads (observed live: steps carried no prototype controls because
        // every landed requirement arrived link-anchored but citation-free).
        // Backfilling from tp_document_image_link rows already in status
        // 'linked' is deterministic ledger data, never a low-confidence guess:
        // pending candidates stay out until a human one-click confirms them.
        java.util.Map<Long, java.util.SortedSet<Long>> effectiveChunkLinks = null;
        for (ExtractionItem req : selectedItems == null ? List.<ExtractionItem>of() : selectedItems) {
            ExtractionItem item = req == null ? null : byId.get(req.id());
            if (item == null || item.requirementId() != null || !hasText(item.title())) {
                skipped++; // preview has no such id / already landed (idempotent) / titleless
                continue;
            }
            // The joint channel satisfies the gate through its own entries: an
            // item with at least one block-pointing anchor source is anchored
            // even when no single-document chunk stamp exists (joint previews
            // attribute per contributing document). All-invalid entries count
            // as no anchor - same hold posture as the legacy chunk-less face.
            if (item.chunkId() == null
                    && com.sixbean.testpike.core.requirement.api.dto.RequirementSourceAnchor
                            .sanitizeSources(item.anchorSources()).isEmpty()) {
                skipped++;
                heldAnchorless++;
                continue; // evidence never resolved to a source chunk: no landing
            }
            ExtractionDisposition disposition = ExtractionDisposition.parse(
                    dispositions == null ? null : dispositions.get(item.id()));
            if (disposition == ExtractionDisposition.KEEP_AS_IS) {
                skipped++; // human closed the item: no card, no write, no anchor change
                continue;
            }
            // Same single-source gate as the manual door (design A7): when the
            // project already carries this homonym the confirm never creates a
            // second row behind the reviewer's back - unless the reviewer
            // vouched FORCE_NEW, which lands through the same service chain
            // with an override audit naming the blocked match. Without that
            // vouch the item re-emerges as an anchored update-proposal card
            // behind the human one-click door (auto-apply is never wired here).
            var verdict = dedupGate.evaluateRequirement(state.projectId(), item.title());
            if (verdict.blocksCreate() && disposition != ExtractionDisposition.FORCE_NEW) {
                var outcome = updateProposalService.propose(operatorId, state.projectId(),
                        documentId, item, verdict.matched());
                if (outcome == ExtractionUpdateProposalService.Outcome.MINTED) {
                    drafted++;
                } else {
                    skipped++; // card already in place / target gone: never resend, never land
                }
                continue;
            }
            // Picture anchors cited in the evidence resolve to asset ids of
            // THIS document only: a citation naming an image the harvest never
            // recorded under this document is dropped (kept count is logged),
            // never attached across documents. The evidence itself stays
            // verbatim, tokens included, so the excerpt contract is untouched.
            java.util.List<Long> citedImages =
                    com.sixbean.testpike.core.document.domain.component.PrototypeAnchorCitations
                            .parse(item.evidence());
            java.util.List<Long> attributedImages = citedImages;
            if (item.chunkId() != null) {
                if (effectiveChunkLinks == null) {
                    effectiveChunkLinks = loadEffectiveChunkLinks(documentId);
                }
                java.util.SortedSet<Long> viaLink = effectiveChunkLinks.get(item.chunkId());
                if (viaLink != null && !viaLink.isEmpty()) {
                    java.util.TreeSet<Long> merged = new java.util.TreeSet<>(citedImages);
                    merged.addAll(viaLink);
                    attributedImages = List.copyOf(merged);
                }
            }
            java.util.List<Long> attachedImages = List.of();
            if (!attributedImages.isEmpty()) {
                if (ownedImageIds == null) {
                    ownedImageIds = new java.util.HashSet<>(jdbcTemplate.queryForList(
                            "SELECT id FROM tp_document_image WHERE document_id=?",
                            Long.class, documentId));
                }
                java.util.Set<Long> owned = ownedImageIds;
                attachedImages = attributedImages.stream().filter(owned::contains).toList();
                if (attachedImages.size() < attributedImages.size()) {
                    log.warn("picture citations outside this document's assets are dropped,"
                                    + " never hard-attached documentId={} cited={} kept={}",
                            documentId, attributedImages.size(), attachedImages.size());
                }
            }
            var info = requirementService.create(operatorId, new RequirementCreateInput(
                    state.projectId(), 2, ExtractionSourceId.forDocument(documentId),
                    item.title(), item.acceptanceCriteria(), com.sixbean.testpike.common.util.ChapterEchoStrip.strip(item.chapter()),
                    disposition == ExtractionDisposition.FORCE_NEW,
                    // Evidence anchor travels with the adoption : the verbatim
                    // excerpt and its chunk id land on the requirement row itself so
                    // the generation chain can pull the original text block later.
                    // Items without any anchor info stay exactly as before (null).
                    com.sixbean.testpike.core.requirement.api.dto.RequirementSourceAnchor
                            .ofNullable(documentId, item.chunkId(), item.evidence(), attachedImages,
                                    item.anchorSources())));
            byId.put(item.id(), new ExtractionItem(item.id(), item.title(),
                    item.acceptanceCriteria(), com.sixbean.testpike.common.util.ChapterEchoStrip.strip(item.chapter()), item.confidence(),
                    true, info.id(), item.evidence(), item.chunkId(), item.anchorSources(),
                    item.ambiguity(), item.conflict()));
            created++;
            createdRequirementIds.add(info.id());
            // A checked-and-landed point is a human adoption of the extraction
            // output (behavior outcome wiring): single-source intake, WARN-only
            // — ledger trouble never rolls back the confirm transaction.
            outcomeIntake.recordReviewVerdict(
                    com.sixbean.testpike.core.behavior.domain.component.OutcomeChannel.CHIP,
                    info.id(), "adopted", String.valueOf(info.id()), state.projectId());
        }
        if (created > 0) {
            jdbcTemplate.update("UPDATE tp_document SET extraction_json=?::jsonb, "
                            + "updated_at=now() WHERE id=?",
                    toJson(new ArrayList<>(byId.values())), documentId);
        }
        if (heldAnchorless > 0) {
            log.warn("F2 commit held back anchor-less entries documentId={} count={}",
                    documentId, heldAnchorless);
        }
        return new ConfirmExtractionResult(created, skipped, drafted, createdRequirementIds);
    }

    /** chunk id -> ascending distinct ids of this document's pictures already
     * in status 'linked'. One read per confirm transaction; foreign or
     * pending rows can never appear because the query is document-scoped and
     * status-pinned. */
    private java.util.Map<Long, java.util.SortedSet<Long>> loadEffectiveChunkLinks(long documentId) {
        java.util.Map<Long, java.util.SortedSet<Long>> byChunk = new java.util.HashMap<>();
        jdbcTemplate.query(
                "SELECT chunk_id, image_id FROM tp_document_image_link"
                        + " WHERE document_id = ? AND status = 'linked'",
                rs -> {
                    byChunk.computeIfAbsent(rs.getLong("chunk_id"),
                            k -> new java.util.TreeSet<>()).add(rs.getLong("image_id"));
                },
                documentId);
        return byChunk;
    }


    @Override
    @Transactional
    public void writeExtractionResult(long documentId, List<ExtractionItem> items,
                                      String extractToken) {
        lockStatus(documentId);
        DocumentExtractState state = loadState(documentId);
        List<ExtractionItem> merged = mergeByIdempotentTitle(
                readExtractionJson(state.extractionJson()), items);
        // Granularity observation (candidate hint only): count preview rows whose
        // shape belongs to the asset layer or to document meta. Nothing is
        // dropped or rewritten here — a human still decides what to adopt, and
        // the reviewer-facing hint rides the preview once wired.
        int assetCandidates = countAssetLayerCandidates(merged);
        if (assetCandidates > 0) {
            log.info("extraction preview holds {} asset-layer candidates out of {} rows"
                            + " (element/data-item/meta); candidates only, rows unchanged"
                            + " documentId={}", assetCandidates, merged.size(), documentId);
        }
        int updated = jdbcTemplate.update("UPDATE tp_document SET status=?, extraction_json=?::jsonb, "
                        + "extract_error=?, updated_at=now() "
                        + "WHERE id=? AND status IN (?,?) AND extract_token=?",
                STATUS_EXTRACTED, toJson(merged), zeroYieldReason(documentId, merged), documentId,
                STATUS_PARSE_OK, STATUS_EXTRACTING, extractToken);
        if (updated == 0) {
            throw rejectionFailure(state, extractToken, false);
        }
        aiGenPublisher.publishKbIngest(new AiKbIngestMessage(
                documentId, state.projectId(), state.createdBy(), System.currentTimeMillis(),
                state.category()));
    }

    /**
     * Reason recorded when a run finishes with nothing to adopt, so the preview
     * says why the list is empty instead of showing a bare "done" (R63 three
     * elements: what happened, why, where to fix). The cause splits on whether
     * the document ever produced text: an image-only document whose
     * transcription failed has nothing for the model to read, so pointing the
     * operator at the model would send them to the wrong door.
     *
     * @return null for a run that produced rows (a successful extraction carries
     *         no error text); the three-element reason for a zero-yield run
     */
    private String zeroYieldReason(long documentId, List<ExtractionItem> merged) {
        if (merged != null && !merged.isEmpty()) {
            return null;
        }
        Integer textChunks = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document_chunk WHERE document_id=?"
                        + " AND coalesce(length(content),0)>0",
                Integer.class, documentId);
        if (textChunks == null || textChunks == 0) {
            return "本轮未产出需求点：该文档没有可读正文，图片转录未成功——请到「系统设置 > 模型管理」启用视觉模型；" // no-cjk-keep: operator-facing refusal (R63 three-element)
                    + "本地 OCR 路需确保 ai-service 侧装有 OCR 运行时，然后在「文档列表」重新发起提取"; // no-cjk-keep: operator-facing refusal tail
        }
        return "本轮未产出需求点：模型读到了正文但没有给出可采纳的条目——请到「文档详情」查看本次转录与分块结果，" // no-cjk-keep: operator-facing refusal (R63 three-element)
                + "或点分块号用「补提此块」定向重试"; // no-cjk-keep: operator-facing refusal tail
    }

    @Override
    @Transactional
    public void markExtractionFailed(long documentId, String errorMsg, String extractToken) {
        lockStatus(documentId);
        DocumentExtractState state = loadState(documentId);
        String human = hasText(errorMsg) ? errorMsg : "需求点提取失败，请重试";
        if (human.length() > 480) {
            human = human.substring(0, 480);
        }
        int updated = jdbcTemplate.update("UPDATE tp_document SET status=?, extract_error=?, "
                        + "updated_at=now() WHERE id=? AND status IN (?,?) AND extract_token=?",
                STATUS_PARSE_OK, human, documentId,
                STATUS_PARSE_OK, STATUS_EXTRACTING, extractToken);
        if (updated == 0) {
            throw rejectionFailure(state, extractToken, true);
        }
    }

    
    /**
     * Builds the keyed stale/idle write-back failure. The four sentences are
     * finite combinations of (round is stale) x (normal vs failure write-back),
     * so each branch carries its own dictionary entry and no CJK fragment is
     * concatenated at runtime — the front end can render every case fully.
     */
    private static ServiceException rejectionFailure(DocumentExtractState state,
                                                     String token, boolean failMark) {
        if (state.status() == STATUS_EXTRACTING
                && !Objects.equals(state.extractToken(), token)) {
            return failMark
                    ? new ServiceException("This document already has a newer extraction run in progress, so this stale failure write-back was ignored - press Refresh on the document detail page to view the latest run",
                                    BizErrorCode.STATE_MACHINE_REJECT)
                            .withMessageKey("document.extraction.stale_failmark_ignored")
                    : new ServiceException("This document already has a newer extraction run in progress, so this stale write-back was ignored - press Refresh on the document detail page to view the latest run",
                                    BizErrorCode.STATE_MACHINE_REJECT)
                            .withMessageKey("document.extraction.stale_writeback_ignored");
        }
        return failMark
                ? new ServiceException("This document is not in the extracting state, so the failure write-back was ignored - no action needed; to extract again, press Re-extract on the document detail page",
                                BizErrorCode.STATE_MACHINE_REJECT)
                        .withMessageKey("document.extraction.idle_failmark_ignored")
                : new ServiceException("This document is not in the extracting state, so the write-back was ignored - no action needed; to extract again, press Re-extract on the document detail page",
                                BizErrorCode.STATE_MACHINE_REJECT)
                        .withMessageKey("document.extraction.idle_writeback_ignored");
    }

    
    private static List<ExtractionItem> mergeByIdempotentTitle(List<ExtractionItem> oldItems,
                                                               List<ExtractionItem> newItems) {
        // selection semantics (mode A) live in the common
        // merge single source shared with the ai-service grouping plane —
        // this consumer only adopts confirmed rows as selected and re-indexes
        // the preview ids 1..N, both unchanged from the legacy behaviour.
        List<ExtractionItem> chosen = com.sixbean.testpike.common.util.TitleIdempotentMerge
                .choosePreservingConfirmed(oldItems, newItems,
                        ExtractionItem::title,
                        item -> item.requirementId() != null,
                        item -> new ExtractionItem(item.id(), item.title(),
                                item.acceptanceCriteria(), com.sixbean.testpike.common.util.ChapterEchoStrip.strip(item.chapter()),
                                item.confidence(), true, item.requirementId(),
                                item.evidence(), item.chunkId(), item.anchorSources(),
                                item.ambiguity(), item.conflict()));
        List<ExtractionItem> result = new ArrayList<>(chosen.size());
        long nextId = 1;
        for (ExtractionItem kept : chosen) {
            result.add(new ExtractionItem(nextId++, kept.title(), kept.acceptanceCriteria(),
                    com.sixbean.testpike.common.util.ChapterEchoStrip.strip(kept.chapter()),
                    kept.confidence(), kept.selected(),
                    kept.requirementId(), kept.evidence(), kept.chunkId(), kept.anchorSources(),
                    kept.ambiguity(), kept.conflict()));
        }
        return result;
    }


    
    /**
     * Adoption door: rewrite every preview row carrying a conflict card with
     * this title to the chosen document's verbatim face, pin the adopted id
     * on the card so it reads closed, and persist once. Same-choice replay
     * is a zero write; re-adopting a different face overwrites the first.
     * Types stay fully qualified here on purpose: this file predates the card
     * imports and the door is its only consumer of the shape.
     */
    @Override
    @Transactional
    public void resolveExtractionConflict(long documentId, String cardTitle, long chosenDocumentId) {
        lockStatus(documentId);
        DocumentExtractState state = loadState(documentId);
        List<ExtractionItem> items = readExtractionJson(state.extractionJson());
        List<ExtractionItem> rebuilt = new ArrayList<>(items.size());
        int booked = 0;
        boolean changed = false;
        for (ExtractionItem item : items) {
            List<com.sixbean.testpike.core.document.api.dto.ExtractionConflictCard> cards =
                    item.conflict();
            com.sixbean.testpike.core.document.api.dto.ExtractionConflictCard matched = null;
            if (cards != null) {
                for (com.sixbean.testpike.core.document.api.dto.ExtractionConflictCard card : cards) {
                    if (Objects.equals(card.title(), cardTitle)) {
                        matched = card;
                        break;
                    }
                }
            }
            if (matched == null) {
                rebuilt.add(item);
                continue;
            }
            booked++;
            com.sixbean.testpike.core.document.api.dto.ExtractionConflictClash face = null;
            if (matched.clash() != null) {
                for (com.sixbean.testpike.core.document.api.dto.ExtractionConflictClash f
                        : matched.clash()) {
                    if (Objects.equals(f.documentId(), chosenDocumentId) && hasText(f.expression())) {
                        face = f;
                        break;
                    }
                }
            }
            if (face == null) {
                throw new ServiceException("文档 " + chosenDocumentId
                                + " 不是矛盾记录「" + cardTitle
                                + "」的参与口径，请在「提取预览」该矛盾卡列出的参与文档中选择其一并重新提交",
                        BizErrorCode.VALIDATION_ERROR).withMessageKey("document.extraction.conflict_doc_not_participant", chosenDocumentId, cardTitle);
            }
            if (Objects.equals(matched.resolvedDocumentId(), chosenDocumentId)
                    && Objects.equals(item.acceptanceCriteria(), face.expression())) {
                rebuilt.add(item);
                continue;
            }
            changed = true;
            List<com.sixbean.testpike.core.document.api.dto.ExtractionConflictCard> nextCards =
                    new ArrayList<>(cards.size());
            for (com.sixbean.testpike.core.document.api.dto.ExtractionConflictCard card : cards) {
                nextCards.add(card == matched
                        ? new com.sixbean.testpike.core.document.api.dto.ExtractionConflictCard(
                                card.title(), card.documentIds(), card.clash(), chosenDocumentId)
                        : card);
            }
            rebuilt.add(new ExtractionItem(item.id(), item.title(), face.expression(),
                    item.chapter(), item.confidence(), item.selected(), item.requirementId(),
                    item.evidence(), item.chunkId(), item.anchorSources(),
                    item.ambiguity(), nextCards));
        }
        if (booked == 0) {
            throw new ServiceException("当前需求提取预览中没有标题为「" + cardTitle
                            + "」的矛盾记录，可能已被处理或提取结果已更新，"
                            + "请重新打开「需求提取」页的「提取预览」查看当前矛盾列表后再选择",
                    BizErrorCode.STATE_MACHINE_REJECT).withMessageKey("document.extraction.conflict_card_missing", cardTitle);
        }
        if (!changed) {
            return;
        }
        jdbcTemplate.update("UPDATE tp_document SET extraction_json=?::jsonb, updated_at=now() "
                        + "WHERE id=?",
                toJson(rebuilt), documentId);
    }


    private int lockStatus(long documentId) {
        try {
            Integer status = jdbcTemplate.queryForObject(
                    "SELECT status FROM tp_document WHERE id=? FOR UPDATE",
                    Integer.class, documentId);
            if (status == null) {
                throw new ServiceException("文档不存在（或已删除），请刷新「文档列表」确认后重新选择文档", BizErrorCode.NOT_FOUND).withMessageKey("document.extraction.doc_not_found");
            }
            return status;
        } catch (EmptyResultDataAccessException e) {
            throw new ServiceException("文档不存在（或已删除），请刷新「文档列表」确认后重新选择文档", BizErrorCode.NOT_FOUND).withMessageKey("document.extraction.doc_not_found");
        }
    }

    private DocumentExtractState loadState(long documentId) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT project_id, status, extract_error, extraction_json::text, extract_token, created_by, doc_category, transcribe_route "
                            + "FROM tp_document WHERE id=?",
                    (rs, n) -> new DocumentExtractState(rs.getLong(1), rs.getInt(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), (Long) rs.getObject(6), rs.getString(7),
                            rs.getString(8)),
                    documentId);
        } catch (EmptyResultDataAccessException e) {
            throw new ServiceException("文档不存在（或已删除），请刷新「文档列表」确认后重新选择文档", BizErrorCode.NOT_FOUND).withMessageKey("document.extraction.doc_not_found");
        }
    }

    private List<ExtractionItem> readExtractionJson(String json) {
        if (!hasText(json)) {
            return new ArrayList<>();
        }
        try {
            List<ExtractionItem> raw = objectMapper.readValue(json,
                    new TypeReference<List<ExtractionItem>>() {
                    });
            // Legacy preview rows may carry a chapter sentinel or a chunk-header
            // echo written before the write boundary normalized it; normalize on
            // the read boundary too so the preview column and confirm persistence
            // never show or store the placeholder as a chapter label.
            List<ExtractionItem> normalized = new ArrayList<>(raw.size());
            for (ExtractionItem item : raw) {
                String chapter = com.sixbean.testpike.common.util.ChapterEchoStrip
                        .strip(item.chapter());
                if (Objects.equals(chapter, item.chapter())) {
                    normalized.add(item);
                    continue;
                }
                normalized.add(new ExtractionItem(item.id(), item.title(),
                        item.acceptanceCriteria(), chapter, item.confidence(), item.selected(),
                        item.requirementId(), item.evidence(), item.chunkId(),
                        item.anchorSources(), item.ambiguity(), item.conflict()));
            }
            return normalized;
        } catch (Exception e) {
            log.warn("F2 extraction_json deserialization failed, treated as an empty preview: {}", e.toString());
            return new ArrayList<>();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new ServiceException("提取预览序列化失败，请在「文档列表」对该文档重新发起提取；反复失败请联系管理员查看服务端日志", BizErrorCode.VALIDATION_ERROR, e).withMessageKey("document.extraction.preview_serialize_failed");
        }
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
