package com.sixbean.testpike.admin.ai.api.dto;

/**
 * Request body of the adaptive multi-round generation entry. Field names are
 * the core bridge contract verbatim ({@code AdaptiveRoundBatchInput}), which in
 * turn is the ai-service door contract, so the object is forwarded whole at
 * every leg instead of being rebuilt field by field.
 *
 * @param projectId          project anchor for model routing, budget and config
 * @param taskId             batch correlation shown in trail frames and logs
 * @param targetType         {@code api} or {@code ui}; blank falls back to api
 * @param seedScenario       starting scenario the supervisor expands (required)
 * @param acceptanceCriteria newline- or semicolon-separated new-coverage criteria
 */
public record AdaptiveRoundGenerateRequest(long projectId, long taskId, String targetType,
                                           String seedScenario, String acceptanceCriteria) {
}
