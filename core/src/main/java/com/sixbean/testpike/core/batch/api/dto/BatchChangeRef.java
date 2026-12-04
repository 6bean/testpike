package com.sixbean.testpike.core.batch.api.dto;

/**
 * One changed object named by a CI/API change set at batch start.
 *
 * The trigger pipeline (api /open/ci run intake) assembles these from the
 * diff it received and forwards them to the batch start endpoint; the batch
 * domain hands them to the risk selector, which resolves the traceability
 * closure and may shrink the run to the disclosed risk subset. Absent or
 * empty means "no change context": the batch runs all members exactly as
 * before (zero drift for every existing caller).
 *
 * @param objectType bus token shared with the linkage registry (case,
 *                   requirement, api_spec, ...); compared case-insensitively
 * @param objectId   id of the changed object inside its own table
 */
public record BatchChangeRef(String objectType, Long objectId) {
}
