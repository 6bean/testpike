package com.sixbean.testpike.aiservice.vision.api.dto;

/**
 * Request to seal one vision run with its terminal state.
 *
 * @param status           terminal state: succeeded, failed or refused
 * @param outputJson       structured answer on success
 * @param errorKey         reason key on failure
 * @param errorText        provider or parser message on failure
 * @param promptTokens     billed prompt tokens
 * @param completionTokens billed completion tokens
 * @param durationMs       wall clock of the run
 */
public record VisionRunFinishRequest(String status, String outputJson, String errorKey,
                                     String errorText, Integer promptTokens,
                                     Integer completionTokens, Integer durationMs) {
}
