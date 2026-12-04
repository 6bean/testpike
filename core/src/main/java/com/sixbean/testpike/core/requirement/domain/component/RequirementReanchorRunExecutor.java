package com.sixbean.testpike.core.requirement.domain.component;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs one batch anchor-reattachment sweep off the request thread so the page
 * gets its run id immediately. Serial by design: two sweeps of the same
 * project would compete for the same disposition rows, and the progress
 * ledger only stays readable when one run owns the face at a time.
 * The pool is daemon and is reclaimed on context shutdown, so no worker
 * outlives the application.
 */
@Component
public class RequirementReanchorRunExecutor {

    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "requirement-reanchor-run");
        thread.setDaemon(true);
        return thread;
    });

    public void submit(Runnable run) {
        worker.submit(run);
    }

    @PreDestroy
    void settle() {
        worker.shutdownNow();
    }
}
