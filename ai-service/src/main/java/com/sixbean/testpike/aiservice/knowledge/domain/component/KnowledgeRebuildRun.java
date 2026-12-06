package com.sixbean.testpike.aiservice.knowledge.domain.component;

import com.sixbean.testpike.aiservice.knowledge.api.dto.KnowledgeReconcileResult;

/**
 * State of one asynchronous knowledge rebuild run, kept by
 * {@link KnowledgeRebuildRunner}. A run moves RUNNING -> DONE or
 * RUNNING -> FAILED exactly once; the terminal snapshot (result or failure
 * message) is what a status reader answers after the work is over, so a
 * caller that lost the start response can still pick the outcome up.
 * <p>Only the newest run is retained by the runner, so memory stays bounded
 * by one snapshot instead of a growing history.
 */
public final class KnowledgeRebuildRun {

    public static final String RUNNING = "RUNNING";
    public static final String DONE = "DONE";
    public static final String FAILED = "FAILED";

    private final String runToken;
    private volatile String status = RUNNING;
    private volatile KnowledgeReconcileResult result;
    private volatile String message;

    public KnowledgeRebuildRun(String runToken) {
        this.runToken = runToken;
    }

    public String runToken() {
        return runToken;
    }

    public String status() {
        return status;
    }

    public boolean running() {
        return RUNNING.equals(status);
    }

    public KnowledgeReconcileResult result() {
        return result;
    }

    public String message() {
        return message;
    }

    public void complete(KnowledgeReconcileResult landed) {
        this.result = landed;
        this.status = DONE;
    }

    public void fail(String reason) {
        this.message = reason;
        this.status = FAILED;
    }
}
