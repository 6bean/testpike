package com.sixbean.testpike.core.requirement.domain.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.events.api.dto.TaskEventRow;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import com.sixbean.testpike.core.events.domain.component.TaskEventWriter;
import com.sixbean.testpike.core.requirement.domain.component.RequirementAnchorRelocator;
import com.sixbean.testpike.core.requirement.domain.component.RequirementAnchorRelocator.ChunkRow;
import com.sixbean.testpike.core.requirement.domain.component.RequirementAnchorRelocator.Match;
import com.sixbean.testpike.core.requirement.domain.component.RequirementReanchorRunExecutor;
import com.sixbean.testpike.core.requirement.domain.service.RequirementAnchorService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Single implementation of anchor reattachment. Every locator call goes through
 * {@link RequirementAnchorRelocator}; this class owns the database reads and the
 * write-back shape only.
 */
@Service
public class RequirementAnchorServiceImpl implements RequirementAnchorService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_CHUNKS_PER_DOCUMENT = 5000;
    private static final int PROBE_CHARS = 24;
    private static final int PROBE_LIMIT = 300;
    private static final int MAX_SWEEP_ROWS = 5000;
    /** Process-ledger kind of the batch reattachment run (shared tail window). */
    public static final String RUN_KIND = "requirement-reanchor";
    /** Hot key of the per-batch progress cadence. */
    public static final String PROGRESS_BATCH_KEY = "requirement.reanchor.progress-batch";
    private static final int PROGRESS_BATCH_DEFAULT = 10;
    private static final int PROGRESS_BATCH_MAX = 200;

    private final JdbcTemplate jdbcTemplate;
    private final RequirementAnchorRelocator relocator;
    private final ConfigService configService;
    private final TaskEventWriter taskEventWriter;
    private final TaskEventWindowReader windowReader;
    private final PlatformTransactionManager transactionManager;
    private final RequirementReanchorRunExecutor runExecutor;

    public RequirementAnchorServiceImpl(JdbcTemplate jdbcTemplate, RequirementAnchorRelocator relocator,
                                        ConfigService configService, TaskEventWriter taskEventWriter,
                                        TaskEventWindowReader windowReader,
                                        PlatformTransactionManager transactionManager,
                                        RequirementReanchorRunExecutor runExecutor) {
        this.jdbcTemplate = jdbcTemplate;
        this.relocator = relocator;
        this.configService = configService;
        this.taskEventWriter = taskEventWriter;
        this.windowReader = windowReader;
        this.transactionManager = transactionManager;
        this.runExecutor = runExecutor;
    }

    @Override
    @Transactional
    public Outcome reanchor(long requirementId, Long targetDocumentId) {
        Map<String, Object> row = loadRequirement(requirementId);
        String anchorRaw = (String) row.get("source_anchor");
        if (anchorRaw == null || anchorRaw.isBlank()) {
            return new Outcome(requirementId, targetDocumentId, Status.NOT_FOUND, null, List.of(), null,
                    "该需求点没有记录来源锚，没有可与文档分块比对的内容。请在该需求点的「查看原文」里按需重新提取，或手动维护正文。");
        }
        ObjectNode anchor;
        try {
            JsonNode parsed = MAPPER.readTree(anchorRaw);
            if (!parsed.isObject()) {
                return malformed(requirementId, targetDocumentId);
            }
            anchor = (ObjectNode) parsed;
        } catch (Exception e) {
            return malformed(requirementId, targetDocumentId);
        }
        long projectId = ((Number) row.get("project_id")).longValue();
        String chapter = (String) row.get("chapter");

        EntryResult primary = relocateEntry(anchor, projectId, targetDocumentId, chapter, true);
        List<EntryResult> joints = new ArrayList<>();
        JsonNode jointNode = anchor.path("anchors");
        if (jointNode.isArray()) {
            for (JsonNode entryNode : jointNode) {
                if (entryNode instanceof ObjectNode entryObject) {
                    joints.add(relocateEntry(entryObject, projectId, targetDocumentId, chapter, false));
                }
            }
        }

        List<EntryResult> changed = new ArrayList<>();
        if (primary.status() == Status.REANCHORED) {
            changed.add(primary);
        }
        for (EntryResult joint : joints) {
            if (joint.status() == Status.REANCHORED) {
                changed.add(joint);
            }
        }
        if (changed.isEmpty()) {
            for (EntryResult joint : joints) {
                if (joint.status() == Status.UNCHANGED) {
                    return new Outcome(requirementId, joint.previousDocumentId(), Status.UNCHANGED,
                            joint.strategy(), joint.chunkIds(), joint.previousDocumentId(), joint.detail());
                }
            }
            if (primary.status() == Status.UNCHANGED) {
                return new Outcome(requirementId, primary.previousDocumentId(), Status.UNCHANGED,
                        primary.strategy(), primary.chunkIds(), primary.previousDocumentId(), primary.detail());
            }
            EntryResult miss = primary.status() == Status.NOT_FOUND ? primary
                    : joints.stream().filter(item -> item.status() == Status.NOT_FOUND).findFirst().orElse(primary);
            return new Outcome(requirementId, targetDocumentId, Status.NOT_FOUND, null, List.of(),
                    miss.previousDocumentId(), miss.detail());
        }

        try {
            jdbcTemplate.update("UPDATE tp_requirement SET source_anchor = ?::jsonb, updated_at = now() "
                    + "WHERE id = ?", MAPPER.writeValueAsString(anchor), requirementId);
        } catch (Exception e) {
            throw new ServiceException("Requirement point %d source anchor could not be stored: %s. Click "
                    + "\"Relink source\" again in the requirement list; if it keeps failing, give the point id and "
                    + "time to an administrator to check the anchor data.",
                    BizErrorCode.INTERNAL_ERROR, requirementId, e.getMessage())
                    .withMessageKey("requirement.anchor.write_back_failed", requirementId, e.getMessage());
        }
        for (EntryResult entry : changed) {
            closeLoss(requirementId, entry.previousDocumentId(), entry.targetDocumentId(), entry.strategy());
        }
        EntryResult head = changed.get(0);
        String detail = changed.size() == 1
                ? "已按" + strategyLabel(head.strategy()) + "把来源锚重新指向文档 " + head.targetDocumentId()
                + " 的分块 " + head.chunkIds()
                : "已重新关联 " + changed.size() + " 处来源锚，首处按" + strategyLabel(head.strategy())
                + "指向文档 " + head.targetDocumentId();
        return new Outcome(requirementId, head.targetDocumentId(), Status.REANCHORED, head.strategy(),
                head.chunkIds(), head.previousDocumentId(), detail);
    }

    @Override
    @Transactional
    public SweepResult reanchorProject(long projectId, Long targetDocumentId) {
        List<Long> rows = openLossRequirementIds(projectId);
        long reanchored = 0;
        long unchanged = 0;
        long notFound = 0;
        List<Outcome> unresolved = new ArrayList<>();
        for (Long requirementId : rows) {
            Outcome outcome;
            try {
                outcome = reanchor(requirementId, targetDocumentId);
            } catch (ServiceException e) {
                notFound++;
                unresolved.add(new Outcome(requirementId, targetDocumentId, Status.NOT_FOUND, null,
                        List.of(), null, e.getMessage()));
                continue;
            }
            switch (outcome.status()) {
                case REANCHORED -> reanchored++;
                case UNCHANGED -> unchanged++;
                default -> {
                    notFound++;
                    unresolved.add(outcome);
                }
            }
        }
        return new SweepResult(rows.size(), reanchored, unchanged, notFound, unresolved);
    }

    @Override
    public ReanchorRun startProjectReanchor(long projectId, Long targetDocumentId) {
        List<Long> requirementIds = openLossRequirementIds(projectId);
        String runId = taskEventWriter.newRunToken();
        String projectRef = String.valueOf(projectId);
        taskEventWriter.step(RUN_KIND, projectRef, runId,
                "批量重新关联原文已发起，待处理 " + requirementIds.size() + " 条",
                requirementIds.isEmpty()
                        ? "项目 " + projectId + " 当前没有待重新关联的丢失锚，无需处理。"
                        : "项目 " + projectId
                        + (targetDocumentId != null
                        ? "，按文档 " + targetDocumentId + " 的当前分块定位"
                        : "，按入库时记录的证据原文在项目文档中定位")
                        + "；每 " + progressBatch() + " 条为一批记录一次进度，可以关闭页面稍后从历史里回看。");
        if (requirementIds.isEmpty()) {
            taskEventWriter.terminal(RUN_KIND, projectRef, runId,
                    "批量重新关联原文结束：没有待处理的需求点", "没有丢失锚需要重新关联。");
            return new ReanchorRun(runId, 0);
        }
        try {
            runExecutor.submit(() -> runProjectReanchor(runId, projectId, targetDocumentId, requirementIds));
        } catch (RuntimeException refused) {
            taskEventWriter.error(RUN_KIND, projectRef, runId, "批量重新关联原文未能启动",
                    "后台执行线程当前不可用（" + rootMessage(refused) + "）。请稍后重新发起；"
                            + "持续失败时把发起时间告知管理员。");
        }
        return new ReanchorRun(runId, requirementIds.size());
    }

    @Override
    public RunEvents runEvents(String runId, long cursor, Integer limit) {
        String projectRef = windowReader.jobRefOf(RUN_KIND, runId);
        if (projectRef == null) {
            throw new ServiceException(
                    "找不到运行号 %s 的重新关联原文记录，可能已超过留存期。"
                            + "请回到需求点列表重新点击「批量重新关联原文」。",
                    BizErrorCode.NOT_FOUND, runId)
                    .withMessageKey("requirement.reanchor.run.missing", runId);
        }
        long from = Math.max(0, cursor);
        List<RunEvent> events = windowReader.sinceRunToken(RUN_KIND, runId, from, limit).stream()
                .map(row -> new RunEvent(row.cursor(), row.level(), row.summary(), row.detail(), row.landedAt()))
                .toList();
        Long projectId;
        try {
            projectId = Long.parseLong(projectRef);
        } catch (NumberFormatException unreadable) {
            projectId = null;
        }
        return new RunEvents(runId, projectId, from, windowReader.sealed(RUN_KIND, runId), events);
    }

    /**
     * Background body of one batch run: each requirement commits inside its own
     * transaction, so a failure on one row neither rolls back the rows already
     * done nor stops the remaining ones. Progress lands once per batch; the
     * terminal frame carries the totals and every unresolved reason.
     */
    private void runProjectReanchor(String runId, long projectId, Long targetDocumentId,
                                    List<Long> requirementIds) {
        String projectRef = String.valueOf(projectId);
        int batchSize = progressBatch();
        TransactionTemplate itemTransaction = new TransactionTemplate(transactionManager);
        long reanchored = 0;
        long unchanged = 0;
        long notFound = 0;
        int processed = 0;
        int sinceEvent = 0;
        String latest = null;
        List<String> unresolved = new ArrayList<>();
        try {
            for (Long requirementId : requirementIds) {
                Outcome outcome;
                try {
                    outcome = itemTransaction.execute(status -> reanchor(requirementId, targetDocumentId));
                } catch (RuntimeException itemFailure) {
                    notFound++;
                    unresolved.add("需求点 " + requirementId + "：" + rootMessage(itemFailure));
                    latest = "需求点 " + requirementId + " 处理失败，其余照常继续";
                    processed++;
                    sinceEvent++;
                    if (sinceEvent >= batchSize) {
                        writeProgress(projectRef, runId, processed, requirementIds.size(),
                                reanchored, unchanged, notFound, latest);
                        sinceEvent = 0;
                    }
                    continue;
                }
                switch (outcome.status()) {
                    case REANCHORED -> {
                        reanchored++;
                        latest = "需求点 " + requirementId + " 已重新关联到文档 " + outcome.targetDocumentId();
                    }
                    case UNCHANGED -> {
                        unchanged++;
                        latest = "需求点 " + requirementId + " 的来源锚已可读，未做改动";
                    }
                    default -> {
                        notFound++;
                        unresolved.add("需求点 " + requirementId + "：" + outcome.detail());
                        latest = "需求点 " + requirementId + " 未找到可匹配的原文分块";
                    }
                }
                processed++;
                sinceEvent++;
                if (sinceEvent >= batchSize) {
                    writeProgress(projectRef, runId, processed, requirementIds.size(),
                            reanchored, unchanged, notFound, latest);
                    sinceEvent = 0;
                }
            }
            writeProgress(projectRef, runId, processed, requirementIds.size(),
                    reanchored, unchanged, notFound, latest);
            taskEventWriter.terminal(RUN_KIND, projectRef, runId,
                    "批量重新关联原文完成：已重挂 " + reanchored + " 条，未变 " + unchanged
                            + " 条，未找到 " + notFound + " 条（共 " + processed + " 条）",
                    unresolved.isEmpty()
                            ? "全部需求点处理完毕，没有遗留。"
                            : "仍有 " + unresolved.size() + " 条未能重新关联：\n" + String.join("\n", unresolved));
        } catch (RuntimeException interrupted) {
            taskEventWriter.error(RUN_KIND, projectRef, runId, "批量重新关联原文中断",
                    "处理到第 " + processed + " 条时中断：" + rootMessage(interrupted)
                            + "。已处理成功的 " + reanchored + " 条已各自生效；"
                            + "可再次点击「批量重新关联原文」，已可读的来源锚会记作未变。");
        }
    }

    private void writeProgress(String projectRef, String runId, int processed, int total,
                               long reanchored, long unchanged, long notFound, String latest) {
        taskEventWriter.step(RUN_KIND, projectRef, runId,
                "已处理 " + processed + "/" + total + "：已重挂 " + reanchored + "、未变 " + unchanged
                        + "、未找到 " + notFound,
                latest == null ? "处理中。" : latest + "。");
    }

    private List<Long> openLossRequirementIds(long projectId) {
        return jdbcTemplate.queryForList(
                "SELECT a.requirement_id FROM tp_requirement_anchor_audit a "
                        + "JOIN tp_requirement r ON r.id = a.requirement_id AND r.deleted = 0 "
                        + "WHERE r.project_id = ? AND a.resolved_at IS NULL "
                        + "ORDER BY a.requirement_id LIMIT " + MAX_SWEEP_ROWS,
                Long.class, projectId);
    }

    private int progressBatch() {
        String raw = configService.getValue(PROGRESS_BATCH_KEY, String.valueOf(PROGRESS_BATCH_DEFAULT));
        try {
            return Math.min(Math.max(Integer.parseInt(raw.trim()), 1), PROGRESS_BATCH_MAX);
        } catch (RuntimeException drift) {
            return PROGRESS_BATCH_DEFAULT;
        }
    }

    private static String rootMessage(Throwable failure) {
        Throwable cursor = failure;
        while (cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        String message = cursor.getMessage();
        return message == null || message.isBlank() ? cursor.getClass().getSimpleName() : message;
    }

    @Override
    public void assertAnchorOwnership(Long documentId, List<Long> chunkIds) {
        if (documentId == null || chunkIds == null || chunkIds.isEmpty()) {
            return;
        }
        List<Long> ids = chunkIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, document_id FROM tp_document_chunk WHERE id IN (" + placeholders + ")",
                ids.toArray());
        Map<Long, Long> actualDocuments = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            long chunkId = ((Number) row.get("id")).longValue();
            long actualDocumentId = ((Number) row.get("document_id")).longValue();
            if (actualDocumentId != documentId) {
                actualDocuments.put(chunkId, actualDocumentId);
            }
        }
        if (!actualDocuments.isEmpty()) {
            StringBuilder offenders = new StringBuilder();
            for (Map.Entry<Long, Long> entry : actualDocuments.entrySet()) {
                if (offenders.length() > 0) {
                    offenders.append("；");
                }
                offenders.append("分块 ").append(entry.getKey())
                        .append(" 属于文档 ").append(entry.getValue());
            }
            throw new ServiceException(
                    "来源锚指向了别的文档：锚声明文档 %d，但%s，锚会读不回原文。"
                            + "请在该需求点的「查看原文」里重新关联原文；若这是新采纳的需求点，"
                            + "请在「需求提取」页按同一条目重新采纳，新采纳会带正确的来源块。",
                    BizErrorCode.VALIDATION_ERROR, documentId, offenders.toString())
                    .withMessageKey("requirement.anchor.mixed_source", documentId, offenders.toString());
        }
    }

    private EntryResult relocateEntry(ObjectNode entry, long projectId, Long explicitDocumentId,
                                      String chapterHint, boolean topLevel) {
        Long previousDocumentId = longOrNull(entry.get("documentId"));
        List<Long> previousChunkIds = longList(entry.get("chunkIds"));
        String evidence = entry.path("evidence").isTextual() ? entry.path("evidence").asText() : null;

        List<ChunkRow> pool = explicitDocumentId != null
                ? chunksOf(explicitDocumentId)
                : probeChunks(projectId, evidence);
        if (pool.isEmpty()) {
            String where = explicitDocumentId != null
                    ? "文档 " + explicitDocumentId + " 当前没有可读取的原文分块"
                    : "本项目没有找到包含该证据原文的文档分块";
            return EntryResult.notFound(previousDocumentId, where
                    + "。请在「需求提取」页重新上传或重新提取该文档；完成后在本需求点的「查看原文」里点「重新关联原文」重试。");
        }
        if (!previousChunkIds.isEmpty()
                && anchorReadsBack(previousDocumentId, previousChunkIds, explicitDocumentId)) {
            return EntryResult.unchanged(previousDocumentId, previousChunkIds,
                    "来源锚已经指向可读取的分块，未做改动。");
        }
        Match match = relocator.locate(evidence, chapterHint, pool);
        if (match == null) {
            return EntryResult.notFound(previousDocumentId,
                    "没有分块与入库时的证据原文匹配（证据 " + snippet(evidence)
                            + "）。请在「需求提取」页重新提取该文档后再试；仍不匹配时可手动编辑该需求点补全正文。");
        }
        entry.put("documentId", match.documentId());
        ArrayNode chunkIds = entry.putArray("chunkIds");
        chunkIds.add(match.chunkId());
        ObjectNode from = entry.putObject("reanchoredFrom");
        if (previousDocumentId != null) {
            from.put("documentId", previousDocumentId);
        }
        ArrayNode previousIds = from.putArray("chunkIds");
        previousChunkIds.forEach(previousIds::add);
        entry.put("reanchoredAt", OffsetDateTime.now().toString());
        entry.put("reanchorReason", match.strategy());
        if (!topLevel) {
            entry.put("matchedEvidence", snippet(evidence));
        }
        return EntryResult.reanchored(previousDocumentId, List.of(match.chunkId()),
                match.documentId(), match.strategy());
    }

    /** True when the anchor reads back exactly the way the user-facing chunk
     *  door reads it: its declared document row still exists and every recorded
     *  chunk id sits inside that same document. A mixed-source anchor (chunks
     *  owned by another document, or a document row that went away) is not
     *  readable, so it must go through relocation instead of answering
     *  unchanged. This is the idempotency gate and the read gate at once, so
     *  the answer and the dialog can never contradict each other. */
    private boolean anchorReadsBack(Long documentId, List<Long> chunkIds, Long explicitDocumentId) {
        if (documentId == null) {
            return false;
        }
        if (explicitDocumentId != null && explicitDocumentId.longValue() != documentId.longValue()) {
            return false;
        }
        Boolean documentExists = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM tp_document WHERE id = ?)", Boolean.class, documentId);
        if (!Boolean.TRUE.equals(documentExists)) {
            return false;
        }
        return allChunksAt(chunkIds, documentId);
    }

    /** True when every recorded chunk still exists and, when a document is
     *  declared, all of them sit in that document. */
    private boolean allChunksAt(List<Long> chunkIds, Long documentId) {
        String placeholders = String.join(",", java.util.Collections.nCopies(chunkIds.size(), "?"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, document_id FROM tp_document_chunk WHERE id IN (" + placeholders + ")",
                chunkIds.toArray());
        if (rows.size() != chunkIds.size()) {
            return false;
        }
        for (Map<String, Object> row : rows) {
            long actualDocumentId = ((Number) row.get("document_id")).longValue();
            if (documentId != null && actualDocumentId != documentId) {
                return false;
            }
        }
        return true;
    }

    private List<ChunkRow> chunksOf(long documentId) {
        return jdbcTemplate.query(
                "SELECT id, document_id, seq, chapter, content FROM tp_document_chunk "
                        + "WHERE document_id = ? ORDER BY seq LIMIT " + MAX_CHUNKS_PER_DOCUMENT,
                (rs, index) -> new ChunkRow(rs.getLong("id"), rs.getLong("document_id"),
                        rs.getInt("seq"), rs.getString("chapter"), rs.getString("content")),
                documentId);
    }

    private List<ChunkRow> probeChunks(long projectId, String evidence) {
        String probe = evidence == null ? "" : evidence.trim();
        if (probe.isEmpty()) {
            return List.of();
        }
        if (probe.length() > PROBE_CHARS) {
            probe = probe.substring(0, PROBE_CHARS);
        }
        String pattern = "%" + probe.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbcTemplate.query(
                "SELECT c.id, c.document_id, c.seq, c.chapter, c.content "
                        + "FROM tp_document_chunk c JOIN tp_document d ON d.id = c.document_id "
                        + "WHERE d.project_id = ? AND c.content ILIKE ? ESCAPE '\\' "
                        + "ORDER BY d.id DESC, c.seq LIMIT " + PROBE_LIMIT,
                (rs, index) -> new ChunkRow(rs.getLong("id"), rs.getLong("document_id"),
                        rs.getInt("seq"), rs.getString("chapter"), rs.getString("content")),
                projectId, pattern);
    }

    private void closeLoss(long requirementId, Long previousDocumentId, long targetDocumentId, String strategy) {
        if (previousDocumentId == null) {
            return;
        }
        jdbcTemplate.update("UPDATE tp_requirement_anchor_audit SET resolved_at = now(), "
                        + "reanchored_to = ?, reanchor_reason = ? "
                        + "WHERE requirement_id = ? AND anchor_document_id = ? AND resolved_at IS NULL",
                targetDocumentId, strategy, requirementId, previousDocumentId);
    }

    private Outcome malformed(long requirementId, Long targetDocumentId) {
        return new Outcome(requirementId, targetDocumentId, Status.NOT_FOUND, null, List.of(), null,
                "该需求点的来源锚内容无法解析，没有可用来比对原文的字段。请在该需求点的「查看原文」里重新提取该文档；"
                        + "若该需求点仍需保留正文，请以手动编辑方式维护。");
    }

    private Map<String, Object> loadRequirement(long requirementId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, project_id, chapter, source_anchor::text AS source_anchor "
                        + "FROM tp_requirement WHERE id = ? AND deleted = 0", requirementId);
        if (rows.isEmpty()) {
            throw new ServiceException("需求点 %d 不存在或已被删除，请在「需求点管理」列表刷新后重试。",
                    BizErrorCode.NOT_FOUND, requirementId)
                    .withMessageKey("requirement.get.missing", requirementId);
        }
        return rows.get(0);
    }

    private static String strategyLabel(String strategy) {
        if (RequirementAnchorRelocator.STRATEGY_EVIDENCE.equals(strategy)) {
            return "原文逐字包含";
        }
        if (RequirementAnchorRelocator.STRATEGY_CHAPTER.equals(strategy)) {
            return "同章节邻近";
        }
        return "文本重合度";
    }

    private static String snippet(String evidence) {
        if (evidence == null || evidence.isBlank()) {
            return "（入库时没有记录逐字证据）";
        }
        String trimmed = evidence.trim();
        return "“" + (trimmed.length() > 24 ? trimmed.substring(0, 24) + "…" : trimmed) + "”";
    }

    private static Long longOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asLong();
        }
        if (node.isTextual()) {
            try {
                return Long.parseLong(node.asText().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static List<Long> longList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : node) {
            Long id = longOrNull(item);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** Per-entry relocation result carried inside one call. */
    private record EntryResult(Status status, Long previousDocumentId, List<Long> chunkIds,
                               Long targetDocumentId, String strategy, String detail) {

        static EntryResult reanchored(Long previousDocumentId, List<Long> chunkIds,
                                      Long targetDocumentId, String strategy) {
            return new EntryResult(Status.REANCHORED, previousDocumentId, chunkIds, targetDocumentId,
                    strategy, "已重新关联。");
        }

        static EntryResult unchanged(Long previousDocumentId, List<Long> chunkIds, String detail) {
            return new EntryResult(Status.UNCHANGED, previousDocumentId, chunkIds, null, null, detail);
        }

        static EntryResult notFound(Long previousDocumentId, String detail) {
            return new EntryResult(Status.NOT_FOUND, previousDocumentId, List.of(), null, null, detail);
        }
    }
}
