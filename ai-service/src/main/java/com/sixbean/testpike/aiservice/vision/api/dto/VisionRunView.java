package com.sixbean.testpike.aiservice.vision.api.dto;

import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger.Entry;

import java.time.Instant;

/**
 * One vision run as the ledger drawer and the comparison window read it.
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

    /** Mirror of one ledger row. */
    public static VisionRunView from(Entry entry) {
        return new VisionRunView(entry.id(), entry.feature(), entry.targetType(), entry.targetId(),
                entry.inputDigest(), entry.promptVersion(), entry.model(), entry.status(),
                entry.outputJson(), entry.errorKey(), entry.errorText(), entry.promptTokens(),
                entry.completionTokens(), entry.durationMs(), entry.createdAt(), entry.finishedAt());
    }

    /** A request the ledger declined; no row exists for it. */
    public static VisionRunView refused(String feature, String targetType, String targetId,
                                        String errorKey, String errorText) {
        return new VisionRunView(0L, feature, targetType, targetId, null, null, null,
                VisionRunLedger.STATUS_REFUSED, null, errorKey, errorText,
                null, null, null, null, null);
    }

    /** True when the request was declined instead of booked. */
    public boolean refused() {
        return id <= 0L;
    }
}
