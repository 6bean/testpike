package com.sixbean.testpike.core.requirement.domain.service;

import java.util.List;

/**
 * Reattaches requirement anchors that lost their source document, and guards
 * new anchor writes against mixed-source entries (an anchor whose document id
 * and chunk ids come from two different documents).
 */
public interface RequirementAnchorService {

    /** Outcome states of one reattachment attempt. */
    enum Status {
        /** Anchor now points at live chunks of the target document. */
        REANCHORED,
        /** Anchor was already readable; nothing was written. */
        UNCHANGED,
        /** No locator met its bar; the loss stays open and carries a reason. */
        NOT_FOUND
    }

    /**
     * One reattachment result. {@code detail} is the operator-facing sentence:
     * for NOT_FOUND it names what was compared and where the recovery path is
     * (R63 three elements); for the other states it names the strategy used.
     */
    record Outcome(long requirementId, Long targetDocumentId, Status status, String strategy,
                   List<Long> chunkIds, Long previousDocumentId, String detail) {
    }

    /** Batch result over one project's open losses; unresolved rows carry their own detail. */
    record SweepResult(long total, long reanchored, long unchanged, long notFound,
                       List<Outcome> unresolved) {
    }

    /** Handle of a launched batch reattachment run: the run id the page polls. */
    record ReanchorRun(String runId, long total) {
    }

    /** One process-event row of a run, as the progress window consumes it. */
    record RunEvent(long cursor, String level, String summary, String detail, String landedAt) {
    }

    /** Cursor window of one run plus the settle mark the page watches for. */
    record RunEvents(String runId, Long projectId, long cursor, boolean finished,
                     List<RunEvent> events) {
    }

    /**
     * Reattaches one requirement. A null target lets the service pick the target
     * document by searching the project's live chunks for the stored excerpt.
     */
    Outcome reanchor(long requirementId, Long targetDocumentId);

    /**
     * Reattaches every open loss of one project (rows in the disposition ledger
     * without resolved_at). A null target searches each project's documents.
     */
    SweepResult reanchorProject(long projectId, Long targetDocumentId);

    /**
     * Launches the same sweep as a background run: the call answers a run id
     * immediately, every requirement commits on its own, and one process event
     * per progress batch (hot key {@code requirement.reanchor.progress-batch})
     * lands in the shared ledger so the page can follow without blocking.
     */
    ReanchorRun startProjectReanchor(long projectId, Long targetDocumentId);

    /**
     * Cursor window of one launched run. An unknown run id answers a refusal
     * that names the re-entry path instead of an empty silent window.
     */
    RunEvents runEvents(String runId, long cursor, Integer limit);


    /**
     * Write-side consistency gate: refuses an anchor whose chunk ids belong to a
     * document other than the declared one. Chunk ids that no longer exist are
     * not a mixed source (they are the historical dangling shape) and pass.
     */
    void assertAnchorOwnership(Long documentId, List<Long> chunkIds);
}
