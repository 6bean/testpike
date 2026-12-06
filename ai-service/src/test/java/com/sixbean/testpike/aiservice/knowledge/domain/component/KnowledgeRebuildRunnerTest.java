package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeReconcileResult;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeReconcileService;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Behaviour of the asynchronous rebuild runner: a start answers at once with
 * a run token, a second start while the run is in flight answers the same
 * run (no doubled embedding work), the terminal snapshot keeps the rebuild
 * summary, and a start after the terminal state opens a new run.
 */
class KnowledgeRebuildRunnerTest {

    private final CountDownLatch rebuildEntered = new CountDownLatch(1);
    private final CountDownLatch rebuildRelease = new CountDownLatch(1);
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final TaskProcessEventStore store = new TaskProcessEventStore(jdbc);
    private final KnowledgeReconcileService service = mock(KnowledgeReconcileService.class);

    private KnowledgeRebuildRunner runner;

    @AfterEach
    void tearDown() {
        rebuildRelease.countDown();
        if (runner != null) {
            runner.shutdown();
        }
    }

    @Test
    void startAnswersAtOnceAndKeepsTheRunSingleFlight() throws Exception {
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        when(service.rebuildAll(anyBoolean(), any(KnowledgeRebuildListener.class))).thenAnswer(invocation -> {
            KnowledgeRebuildListener listener = invocation.getArgument(1);
            rebuildEntered.countDown();
            rebuildRelease.await(10, TimeUnit.SECONDS);
            listener.onDocumentProcessed(1, 2);
            listener.onDocumentProcessed(2, 2);
            return new KnowledgeReconcileResult(List.of(1L, 2L), List.of(9L), 2, 5,
                    List.of(), List.of(), 0);
        });
        runner = new KnowledgeRebuildRunner(service, store, 1);

        KnowledgeRebuildRun first = runner.start();
        assertEquals(KnowledgeRebuildRun.RUNNING, first.status());
        assertTrue(rebuildEntered.await(5, TimeUnit.SECONDS), "the rebuild must leave the request thread");

        KnowledgeRebuildRun second = runner.start();
        assertEquals(first.runToken(), second.runToken(), "a double click answers the run in flight");

        rebuildRelease.countDown();
        verify(jdbc, timeout(5000).atLeast(3))
                .update(anyString(), any(MapSqlParameterSource.class));
        waitUntilTerminal(first);
        assertEquals(KnowledgeRebuildRun.DONE, first.status());
        assertNotNull(first.result());
        assertEquals(2, first.result().repairedDocIds().size());
        assertEquals(5, first.result().vectorRowsAfter());
        assertTrue(runner.events(first.runToken(), 0, 10).isEmpty(),
                "an empty event window is answered as an empty list, never as null");
    }

    @Test
    void aStartAfterTheTerminalStateOpensANewRun() throws Exception {
        when(service.rebuildAll(anyBoolean(), any(KnowledgeRebuildListener.class)))
                .thenReturn(new KnowledgeReconcileResult(List.of(), List.of(), 0, 0,
                        List.of(), List.of(), 0));
        runner = new KnowledgeRebuildRunner(service, store, 1);

        KnowledgeRebuildRun first = runner.start();
        waitUntilTerminal(first);

        KnowledgeRebuildRun next = runner.start();
        assertNotEquals(first.runToken(), next.runToken());
    }

    @Test
    void aFailureKeepsTheReasonInsteadOfSwallowingIt() throws Exception {
        when(service.rebuildAll(anyBoolean(), any(KnowledgeRebuildListener.class)))
                .thenThrow(new IllegalStateException("embedding endpoint down"));
        runner = new KnowledgeRebuildRunner(service, store, 1);

        KnowledgeRebuildRun run = runner.start();
        waitUntilTerminal(run);
        assertEquals(KnowledgeRebuildRun.FAILED, run.status());
        assertTrue(run.message() != null && run.message().contains("embedding endpoint down"));
        verify(jdbc, atLeast(2)).update(anyString(), any(MapSqlParameterSource.class));
    }

    /** A forced start must reach the rebuild as forceAll=true (operator
     *  suspicion of a stale or corrupted vector), while the plain start keeps
     *  the incremental skip. */
    @Test
    void aForcedStartAsksTheRebuildToSkipNothing() throws Exception {
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        when(service.rebuildAll(anyBoolean(), any(KnowledgeRebuildListener.class)))
                .thenReturn(new KnowledgeReconcileResult(List.of(), List.of(), 0, 0,
                        List.of(), List.of(), 0));
        runner = new KnowledgeRebuildRunner(service, store, 1);

        KnowledgeRebuildRun forced = runner.start(true);
        waitUntilTerminal(forced);
        verify(service).rebuildAll(eq(true), any(KnowledgeRebuildListener.class));

        KnowledgeRebuildRun plain = runner.start();
        waitUntilTerminal(plain);
        verify(service).rebuildAll(eq(false), any(KnowledgeRebuildListener.class));
    }

    private void waitUntilTerminal(KnowledgeRebuildRun run) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (run.running() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
    }
}
