package com.sixbean.testpike.admin.requirement.api.dto;

/** Handle of a launched batch reattachment run: the run id plus how many
 *  requirement points the run took on. */
public record RequirementReanchorRunView(String runId, long total) {
}
