package com.sixbean.testpike.admin.ai.api.dto;

/**
 * Request body of the adaptive-round anchor door. The page asks for the row
 * first, opens the shared tail drawer on the returned id and then submits the
 * run with that id — so the frames of an in-flight batch are observable instead
 * of only replayable after the blocking call returns.
 *
 * @param projectId    project anchor for quota attribution and the ownership
 *                     gate of the later replay reads
 * @param seedScenario the starting scenario the run expands, kept on the row
 *                     as its requirement text
 */
public record AdaptiveRoundAnchorRequest(long projectId, String seedScenario) {
}
