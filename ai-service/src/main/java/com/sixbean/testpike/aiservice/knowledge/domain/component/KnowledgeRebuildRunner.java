package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeReconcileResult;
import com.sixbean.testpike.aiservice.knowledge.domain.service.KnowledgeReconcileService;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEventStore;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs a full knowledge rebuild off the request thread and reports its
 * progress through the shared process-event door (table tp_ai_task_event),
 * so the caller gets a run token in milliseconds instead of holding an HTTP
 * connection open for the whole rebuild.
 * <p>Why: a full rebuild re-embeds every active knowledge document, which
 * takes minutes on a real corpus. A synchronous request outlives any
 * sensible read timeout, so the caller used to see a failure ("downstream
 * unreachable" from a read timeout) while the rebuild quietly kept running —
 * a false failure with no way to learn the real outcome.
 * <p>Boundaries: exactly one rebuild runs at a time (a second start answers
 * the run already in flight, so a double click never doubles the embedding
 * work); only the newest run snapshot is retained; the worker is a single
 * reclaimed thread, shut down with the context. Progress failures never fail
 * the rebuild, and the rebuild never fails the caller — its outcome lives in
 * the run snapshot and the closing event frame.
 */
@Component
public final class KnowledgeRebuildRunner {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeRebuildRunner.class);

    /** Reader kind: the frozen literal the events of every rebuild land under. */
    public static final String JOB_KIND = "knowledge-rebuild";
    /** The corpus is global, so every run shares one job reference. */
    public static final String JOB_REF = "global";

    private final KnowledgeReconcileService reconcileService;
    private final TaskProcessEventStore events;
    private final int progressEvery;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "knowledge-rebuild");
        thread.setDaemon(true);
        return thread;
    });

    private final AtomicReference<KnowledgeRebuildRun> current = new AtomicReference<>();

    public KnowledgeRebuildRunner(
            KnowledgeReconcileService reconcileService,
            TaskProcessEventStore events,
            @Value("${ai.knowledge.rebuild.progress-every:10}") int progressEvery) {
        this.reconcileService = reconcileService;
        this.events = events;
        this.progressEvery = progressEvery <= 0 ? 10 : progressEvery;
    }

    /**
     * Starts a rebuild, or answers the run already in flight. The returned
     * snapshot carries the run token the caller polls with.
     */
    public KnowledgeRebuildRun start() {
        return start(false);
    }

    /**
     * Same as {@link #start()}, with the operator's force switch: {@code
     * forceAll=true} re-embeds every active document even when its content and
     * embedding signature are unchanged, while {@code false} keeps the
     * incremental skip. A double click still answers the run in flight, so the
     * switch of a start issued mid-run never changes that run.
     */
    public KnowledgeRebuildRun start(boolean forceAll) {
        while (true) {
            KnowledgeRebuildRun existing = current.get();
            if (existing != null && existing.running()) {
                return existing;
            }
            KnowledgeRebuildRun fresh = new KnowledgeRebuildRun(UUID.randomUUID().toString());
            if (current.compareAndSet(existing, fresh)) {
                launch(fresh, forceAll);
                return fresh;
            }
        }
    }

    /** Latest run snapshot, or null when nothing ran since the process started. */
    public KnowledgeRebuildRun latest() {
        return current.get();
    }

    /** One window of process events of the given run, ascending by cursor. */
    public List<TaskProcessEvent> events(String runToken, long cursor, int limit) {
        int width = limit <= 0 ? 200 : Math.min(limit, 500);
        return events.fetchSince(JOB_KIND, JOB_REF, runToken, cursor, width);
    }

    private void launch(KnowledgeRebuildRun run, boolean forceAll) {
        events.record(JOB_KIND, JOB_REF, run.runToken(), "step",
                "Knowledge rebuild started", null);
        try {
            worker.execute(() -> execute(run, forceAll));
        } catch (RejectedExecutionException rejected) {
            run.fail("the rebuild worker is not accepting work");
            events.record(JOB_KIND, JOB_REF, run.runToken(), "error",
                    "Knowledge rebuild could not start", null);
        }
    }

    private void execute(KnowledgeRebuildRun run, boolean forceAll) {
        try {
            KnowledgeReconcileResult result = reconcileService.rebuildAll(forceAll, (processed, total) -> {
                if (processed >= total || processed % progressEvery == 0) {
                    events.record(JOB_KIND, JOB_REF, run.runToken(), "step",
                            "Re-embedded " + processed + "/" + total + " documents", null);
                }
            });
            run.complete(result);
            // Closing frame carries the terminal level so every tail window
            // stops on it by contract instead of matching summary text.
            events.record(JOB_KIND, JOB_REF, run.runToken(), "terminal",
                    "Knowledge rebuild finished: rebuilt=" + result.repairedDocIds().size()
                            + " orphanDeleted=" + result.orphanDeletedDocIds().size()
                            + " skippedOversized=" + result.skippedOversized().size()
                            + " skippedUnchanged=" + result.skippedUnchanged()
                            + " orphanSkipped=" + result.orphanSkipped()
                            + " vectorRows=" + result.vectorRowsAfter(), null);
        } catch (RuntimeException failure) {
            String reason = failure.getMessage() == null
                    ? failure.getClass().getSimpleName() : failure.getMessage();
            run.fail(reason);
            log.warn("knowledge rebuild run failed runToken={} reason={}", run.runToken(), reason);
            events.record(JOB_KIND, JOB_REF, run.runToken(), "error",
                    "Knowledge rebuild failed: " + reason, null);
        }
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
        try {
            worker.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
