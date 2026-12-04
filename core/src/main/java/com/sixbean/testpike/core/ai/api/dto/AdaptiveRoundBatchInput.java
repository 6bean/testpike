package com.sixbean.testpike.core.ai.api.dto;

/**
 * Request body of the core adaptive multi-round bridge. Field names are the
 * ai-service door contract verbatim ({@code AdaptiveRoundRunRequest}), so the
 * admin leg can forward one object end to end without rebuilding fields.
 *
 * @param projectId          project anchor for model routing, budget and config
 * @param taskId             batch correlation shown in trail frames and logs
 * @param targetType         {@code api} or {@code ui}; blank falls back to api
 * @param seedScenario       starting scenario the supervisor expands (required)
 * @param acceptanceCriteria newline- or semicolon-separated new-coverage criteria
 */
public record AdaptiveRoundBatchInput(long projectId, long taskId, String targetType,
                                      String seedScenario, String acceptanceCriteria) {
}
