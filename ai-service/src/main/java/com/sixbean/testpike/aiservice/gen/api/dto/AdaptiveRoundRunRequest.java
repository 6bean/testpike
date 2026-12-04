package com.sixbean.testpike.aiservice.gen.api.dto;

/**
 * Request body of the adaptive multi-round internal door.
 * <p>Field names are the wire contract of the door; the core/admin bridge and
 * the L3 window post exactly these names.
 *
 * @param projectId          project anchor for model routing, budget and config
 * @param taskId             batch correlation shown in trail frames and logs
 * @param targetType         {@code api} or {@code ui}; blank falls back to api
 * @param seedScenario       starting scenario the supervisor expands (required)
 * @param acceptanceCriteria newline- or semicolon-separated new-coverage criteria
 */
public record AdaptiveRoundRunRequest(long projectId, long taskId, String targetType,
                                      String seedScenario, String acceptanceCriteria) {
}
