package com.sixbean.testpike.aiservice.knowledge.api.dto;

import com.sixbean.testpike.aiservice.knowledge.domain.component.KnowledgeRebuildRun;

/**
 * Snapshot of one knowledge rebuild run as the internal status door answers
 * it. {@code status} is a closed literal (RUNNING / DONE / FAILED); the
 * rebuild summary is present only once the run reached DONE, and
 * {@code message} carries the failure reason for FAILED.
 */
public record KnowledgeRebuildRunView(String runToken, String status, String message,
                                      KnowledgeReconcileResult result) {

    public static KnowledgeRebuildRunView of(KnowledgeRebuildRun run) {
        if (run == null) {
            return null;
        }
        return new KnowledgeRebuildRunView(run.runToken(), run.status(), run.message(), run.result());
    }
}
