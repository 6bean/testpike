package com.sixbean.testpike.admin.apitest.api.dto;

/**
 * Offline re-judge submission from the result panel: the assertion rows the user
 * edited. The response body is not resubmitted — core reads it from the source
 * run's recorded snapshot, so the verdict is judged against exactly what the
 * target returned. Field name mirrors the core input record; a rename on either
 * side would silently drop the payload.
 */
public record RejudgeRunRequest(String assertionsJson) {
}
