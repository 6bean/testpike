package com.sixbean.testpike.core.trace.api.dto;

/**
 * Read-only trace search request. Both {@code projectId} and {@code operatorId}
 * are carried by the server-side caller (ai-service), never by the model:
 * the tool surface the model sees has no field for either value, so a prompt
 * can never widen the visible segment.
 *
 * @param projectId owning project (required, server-carried)
 * @param operatorId current account (required for dialog frames, whose
 * visibility is project AND session owner)
 * @param source {@code exec}, {@code chat} or {@code all} (default)
 * @param keyword free text matched against the stored process payload
 * @param caseId optional case filter for execution snapshots
 * @param days look-back window in days (default 7, ceiling 30)
 * @param limit result row cap (falls back to the configured default)
 */
public record TraceSearchInput(Long projectId, Long operatorId, String source, String keyword,
                               Long caseId, Integer days, Integer limit) {
}
