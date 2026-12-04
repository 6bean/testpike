package com.sixbean.testpike.core.requirement.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.requirement.domain.service.RequirementAnchorService.ReanchorRun;
import com.sixbean.testpike.core.requirement.domain.service.RequirementAnchorService.RunEvent;
import com.sixbean.testpike.core.requirement.domain.service.RequirementAnchorService.RunEvents;
import com.sixbean.testpike.core.support.RequirementDedupFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real-database contract for the background batch reattachment run: the launch
 * answers a run id at once, every requirement commits on its own, progress
 * lands once per batch in the shared process-event ledger, and the cursor
 * window replays exactly the rows after the caller's cursor.
 *
 * Runs against the real dev database - no mocks; fixtures are created through
 * plain inserts and removed by id, factory tables are never truncated.
 */
@SpringBootTest(classes = CoreApplication.class)
class RequirementAnchorReanchorRunTest {

    private final List<Long> createdRequirementIds = new ArrayList<>();
    private final List<Long> createdDocumentIds = new ArrayList<>();

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ApplicationContext appContext;
    @Autowired
    private RequirementAnchorService anchorService;

    private RequirementDedupFixture fixture;
    private long projectId;

    @BeforeEach
    void seedProject() {
        fixture = RequirementDedupFixture.fromContext(appContext, "rar-run", "批量重挂运行契约项目");
        projectId = fixture.projectA();
    }

    @AfterEach
    void cleanupRows() {
        jdbcTemplate.update("DELETE FROM tp_ai_task_event WHERE job_kind = ? AND job_ref = ?",
                "requirement-reanchor", String.valueOf(projectId));
        for (Long id : createdRequirementIds) {
            jdbcTemplate.update("DELETE FROM tp_requirement_anchor_audit WHERE requirement_id = ?", id);
            jdbcTemplate.update("DELETE FROM tp_requirement WHERE id = ?", id);
        }
        for (Long id : createdDocumentIds) {
            jdbcTemplate.update("DELETE FROM tp_document WHERE id = ?", id);
        }
        createdRequirementIds.clear();
        createdDocumentIds.clear();
        fixture.cleanup();
    }

    /** One launched run: batched progress frames, per-row commits, cursor replay. */
    @Test
    void launchedRunCommitsEachRowAndStreamsBatchedProgress() {
        long replacedDocumentId = insertDocument("原文档");
        long restoredDocumentId = insertDocument("替换文档");
        List<Long> recoverable = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String evidence = "第" + i + "条：提交订单后系统自动生成支付单并回调通知";
            insertChunk(restoredDocumentId, i + 1, "支付", evidence + "。");
            long id = insertRequirement("支付单自动生成" + i, anchorJson(replacedDocumentId, evidence));
            insertOpenLoss(id, replacedDocumentId);
            recoverable.add(id);
        }
        long unmatched = insertRequirement("口令强度校验",
                anchorJson(replacedDocumentId, "口令必须包含大小写字母与数字"));
        insertOpenLoss(unmatched, replacedDocumentId);

        ReanchorRun run = anchorService.startProjectReanchor(projectId, restoredDocumentId);

        assertEquals(11, run.total(), "the launch must count every open loss of the project");
        assertNotNull(run.runId());
        RunEvents window = awaitFinished(run.runId());
        String timeline = window.events().stream().map(RunEvent::summary)
                .reduce("", (left, right) -> left + "\n" + right);
        assertTrue(timeline.contains("已处理 10/11"),
                "the first batch of ten must land one progress frame, actual=" + timeline);
        assertTrue(timeline.contains("已处理 11/11"),
                "the tail frame must show the final processed count, actual=" + timeline);
        assertTrue(timeline.contains("已重挂 10"),
                "the terminal summary must carry the reattached count, actual=" + timeline);
        assertTrue(timeline.contains("未找到 1"),
                "the terminal summary must carry the unresolved count, actual=" + timeline);

        for (Long id : recoverable) {
            assertNotNull(resolvedAt(id), "each reattached requirement commits on its own, id=" + id);
        }
        assertNull(resolvedAt(unmatched),
                "a row without matching evidence must stay open while the rest commit");

        long firstCursor = window.events().get(0).cursor();
        RunEvents replay = anchorService.runEvents(run.runId(), firstCursor, 200);
        assertTrue(replay.events().stream().allMatch(event -> event.cursor() > firstCursor),
                "a replayed cursor must return only rows landed after it");
        assertEquals(window.events().size() - 1, replay.events().size(),
                "the same cursor replays exactly the same window");
    }

    /** A project without open losses settles immediately, nothing keeps following. */
    @Test
    void runWithoutOpenLossesFinishesImmediately() {
        ReanchorRun run = anchorService.startProjectReanchor(projectId, null);

        assertEquals(0, run.total());
        RunEvents window = anchorService.runEvents(run.runId(), 0, null);
        assertTrue(window.finished(), "an empty sweep must land its end mark at launch time");
        assertEquals(2, window.events().size(),
                "an empty sweep is exactly one kickoff frame and one end frame");
        assertEquals(projectId, window.projectId());
    }

    /** An unknown run id names the re-entry path instead of answering an empty window. */
    @Test
    void unknownRunIdRefusesWithTheReentryPath() {
        ServiceException refused = assertThrows(ServiceException.class,
                () -> anchorService.runEvents("missing-" + UUID.randomUUID(), 0, null));

        assertEquals("requirement.reanchor.run.missing", refused.getMessageKey());
        assertTrue(refused.getMessage().contains("批量重新关联原文"),
                "the refusal must point back at the list action, actual=" + refused.getMessage());
    }

    private RunEvents awaitFinished(String runId) {
        long deadline = System.currentTimeMillis() + 25_000;
        RunEvents window = anchorService.runEvents(runId, 0, 500);
        while (!window.finished() && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
            window = anchorService.runEvents(runId, 0, 500);
        }
        assertTrue(window.finished(), "the background run must land its end mark within the window");
        return window;
    }

    private Object resolvedAt(long requirementId) {
        List<Object> resolved = jdbcTemplate.queryForList(
                "SELECT resolved_at FROM tp_requirement_anchor_audit WHERE requirement_id = ?",
                Object.class, requirementId);
        return resolved.isEmpty() ? null : resolved.get(0);
    }

    private String anchorJson(long documentId, String evidence) {
        return "{\"documentId\":" + documentId + ",\"chunkIds\":[999999999],"
                + "\"evidence\":\"" + evidence + "\"}";
    }

    private long insertDocument(String name) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_document (project_id, name, file_type, file_hash, size_bytes, status) "
                        + "VALUES (?, ?, 'docx', ?, 1, 1) RETURNING id",
                Long.class, projectId, name, "reanchor-run-fixture-" + UUID.randomUUID());
        createdDocumentIds.add(id);
        return id;
    }

    private long insertChunk(long documentId, int seq, String chapter, String content) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO tp_document_chunk (document_id, chapter, seq, content) "
                        + "VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, documentId, chapter, seq, content);
    }

    private long insertRequirement(String title, String anchorJson) {
        Long id = jdbcTemplate.queryForObject(
                "INSERT INTO tp_requirement (project_id, source, title, acceptance_criteria, status, "
                        + "created_by, source_anchor) VALUES (?, 1, ?, '给定前置条件', 1, "
                        + "(SELECT min(id) FROM tp_user), ?::jsonb) RETURNING id",
                Long.class, projectId, title, anchorJson);
        createdRequirementIds.add(id);
        return id;
    }

    private void insertOpenLoss(long requirementId, long anchorDocumentId) {
        jdbcTemplate.update(
                "INSERT INTO tp_requirement_anchor_audit (requirement_id, anchor_document_id, reason) "
                        + "VALUES (?, ?, 'source-document-deleted') ON CONFLICT DO NOTHING",
                requirementId, anchorDocumentId);
    }
}
