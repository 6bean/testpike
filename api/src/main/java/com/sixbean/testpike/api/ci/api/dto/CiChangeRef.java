package com.sixbean.testpike.api.ci.api.dto;

/**
 * One changed object named by a CI change set at run intake.
 *
 * This is the api-side mirror of the core batch contract (BatchChangeRef):
 * the /open/ci intake forwards it unchanged to the batch start endpoint,
 * where the risk selector may shrink the run to the disclosed risk subset.
 * Absent or empty means "no change context" and the batch runs all members
 * exactly as before.
 *
 * @param objectType bus token shared with the linkage registry (case,
 *                   requirement, api_spec, ...); compared case-insensitively
 * @param objectId   id of the changed object inside its own table
 */
public record CiChangeRef(String objectType, Long objectId) {
}
