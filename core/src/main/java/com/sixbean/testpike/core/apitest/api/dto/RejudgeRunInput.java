package com.sixbean.testpike.core.apitest.api.dto;


/**
 * Offline re-judge submission: the assertion rows the user edited in the result
 * panel. The response itself is not resubmitted — it is read from the source
 * run's recorded step-1 snapshot, so the verdict is judged against exactly what
 * the target returned.
 */
public record RejudgeRunInput(String assertionsJson) {
}
