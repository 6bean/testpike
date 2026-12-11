package com.sixbean.testpike.core.apiaccess.api.dto;

import com.sixbean.testpike.common.exception.RefusalKey;

/**
 * Outcome of one pass-through read.
 *
 * @param endpointKey  catalog key that was asked for
 * @param served       true when the door delivered a usable payload; a target that answers with a
 *                     business-error envelope is returned as a refusal (served false) whose reason
 *                     already names the target's own message, never as a blank payload
 * @param reason       what blocked the call when not served (switch, policy, argument, quota,
 *                     scope, or the refusal the target endpoint itself answered with); null when
 *                     the block travels as a keyed refusal instead of plain text
 * @param httpStatus   status of the target call, 0 when nothing was sent
 * @param dataJson     the target's data payload as JSON text, clipped to the byte ceiling
 * @param truncated    true when the payload exceeded the byte or row ceiling (count reported below)
 * @param rowCount     list rows kept inside the payload, -1 when the payload is not a list
 * @param elapsedMs    target call duration
 * @param refusal      stable key plus parameters for refusals whose sentence lives in the
 *                     consumer-side dictionary instead of this service's literals (the unparseable
 *                     answer shape); null for every other outcome
 */
public record ApiAccessReadResult(
        String endpointKey,
        boolean served,
        String reason,
        int httpStatus,
        String dataJson,
        boolean truncated,
        int rowCount,
        long elapsedMs,
        RefusalKey refusal) {

    /** Outcome without a keyed refusal — the shape every plain-text block already carries. */
    public ApiAccessReadResult(String endpointKey, boolean served, String reason, int httpStatus,
                               String dataJson, boolean truncated, int rowCount, long elapsedMs) {
        this(endpointKey, served, reason, httpStatus, dataJson, truncated, rowCount, elapsedMs, null);
    }

    /** Blocked outcome (nothing left this process). */
    public static ApiAccessReadResult blocked(String endpointKey, String reason) {
        return new ApiAccessReadResult(endpointKey, false, reason, 0, null, false, -1, 0L);
    }
}
