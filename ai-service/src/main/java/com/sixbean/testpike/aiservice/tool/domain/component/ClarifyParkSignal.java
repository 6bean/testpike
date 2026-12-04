package com.sixbean.testpike.aiservice.tool.domain.component;

/**
 * Control signal of a run that parked on a clarification card: the work item
 * is waiting for an operator answer, so the caller must stop the current
 * attempt without recording a failure. Rides a dedicated type — a
 * {@code ServiceException} would be caught by the failure write-back legs and
 * turn an expected pause into a failed task.
 */
public class ClarifyParkSignal extends RuntimeException {

    private final long taskId;
    private final String argumentsJson;

    public ClarifyParkSignal(long taskId, String argumentsJson) {
        super("run parked on a clarification card taskId=" + taskId
                + " question=" + ClarifyAskBridge.question(argumentsJson));
        this.taskId = taskId;
        this.argumentsJson = argumentsJson;
    }

    /** The task the card belongs to. */
    public long taskId() {
        return taskId;
    }

    /** Card body as the model produced it (same payload the ask frame carries). */
    public String argumentsJson() {
        return argumentsJson;
    }
}
