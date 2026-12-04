package com.sixbean.testpike.aiservice.vision.api.dto;

import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger.Entry;

import java.util.Map;

/**
 * Answer to a re-run request. The ledger never opens a second path to the
 * picture pipeline: a face that already has a working door answers with that
 * door so the caller walks it, and a face that has none answers with the
 * reason key that says why in user words.
 *
 * @param outcome    {@link #OUTCOME_EXISTING_DOOR} or {@link #OUTCOME_REFUSED}
 * @param runId      ledger row the request was made for, 0 when the row is missing
 * @param feature    vision face token
 * @param targetType business object kind
 * @param targetId   business object id
 * @param door       door token of the existing re-run path, null when refused
 * @param reasonKey  reason key of a refusal, null when a door is named
 * @param params     values the reason key or the door refers to
 */
public record VisionRerunReceipt(String outcome, long runId, String feature, String targetType,
                                 String targetId, String door, String reasonKey,
                                 Map<String, String> params) {

    /** The face has a working door; the caller walks it. */
    public static final String OUTCOME_EXISTING_DOOR = "existing-door";

    /** The ledger re-ran the face from its archived material and booked a new row. */
    public static final String OUTCOME_REPLAYED = "replayed";

    /** The face cannot be re-run from this row. */
    public static final String OUTCOME_REFUSED = "refused";

    public static VisionRerunReceipt existingDoor(Entry row, String door, Map<String, String> params) {
        return new VisionRerunReceipt(OUTCOME_EXISTING_DOOR, row.id(), row.feature(),
                row.targetType(), row.targetId(), door, null, params);
    }

    /** Answer of a face re-run that already ran: the new ledger row is in params. */
    public static VisionRerunReceipt replayed(Entry row, String door, long newRunId) {
        return new VisionRerunReceipt(OUTCOME_REPLAYED, row.id(), row.feature(),
                row.targetType(), row.targetId(), door, null,
                Map.of("newRunId", String.valueOf(newRunId)));
    }

    public static VisionRerunReceipt refused(Entry row, String reasonKey, Map<String, String> params) {
        return new VisionRerunReceipt(OUTCOME_REFUSED, row.id(), row.feature(),
                row.targetType(), row.targetId(), null, reasonKey, params);
    }

    public static VisionRerunReceipt refusedMissing(long runId) {
        return new VisionRerunReceipt(OUTCOME_REFUSED, runId, null, null, null, null,
                com.sixbean.testpike.aiservice.vision.domain.service.VisionRunService.KEY_RUN_MISSING,
                Map.of("runId", String.valueOf(runId)));
    }
}
