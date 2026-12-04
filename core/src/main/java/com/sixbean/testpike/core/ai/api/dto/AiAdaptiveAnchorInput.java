package com.sixbean.testpike.core.ai.api.dto;

/**
 * Request body of the adaptive multi-round anchor door: the row is created
 * before the run starts so every process frame of the run lands on a task id
 * the shared tail door can replay later.
 *
 * @param projectId    project anchor for quota attribution and the ownership
 *                     gate of the later replay reads
 * @param seedScenario the starting scenario the run expands (kept on the row
 *                     as the requirement text so the run is auditable)
 */
public record AiAdaptiveAnchorInput(long projectId, String seedScenario) {
}
