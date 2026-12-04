package com.sixbean.testpike.admin.vision.api.dto;

import java.time.Instant;

/**
 * One vision analysis run as the ledger drawer and the comparison window read
 * it. Name-for-name mirror of the ai-service row view: this bridge adds no
 * field and applies no second judgement.
 *
 * @param id               ledger row id, 0 for a refused attempt
 * @param feature          vision face token
 * @param targetType       business object kind
 * @param targetId         business object id
 * @param inputDigest      digest of the input material
 * @param promptVersion    prompt template version pinned for the run
 * @param model            model name reported by the provider
 * @param status           running, succeeded, failed or refused
 * @param outputJson       structured answer, null until the run seals
 * @param errorKey         reason key of a refusal or a failure
 * @param errorText        provider or parser message of a failure
 * @param promptTokens     billed prompt tokens
 * @param completionTokens billed completion tokens
 * @param durationMs       wall clock of the run
 * @param createdAt        start time
 * @param finishedAt       terminal time, null while running
 */
public record VisionRunView(long id, String feature, String targetType, String targetId,
                            String inputDigest, String promptVersion, String model, String status,
                            String outputJson, String errorKey, String errorText,
                            Integer promptTokens, Integer completionTokens, Integer durationMs,
                            Instant createdAt, Instant finishedAt) {
}
