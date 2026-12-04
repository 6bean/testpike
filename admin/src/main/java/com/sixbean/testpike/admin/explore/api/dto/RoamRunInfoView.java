package com.sixbean.testpike.admin.explore.api.dto;

/**
 * Roam ledger row owning one explore session (close list). The bridge reads
 * the owning project and run id from here, so close-loop writes never trust
 * a caller-stated attribution.
 *
 * @param runId      the tp_roam_run row id the close-loop doors key on
 * @param projectId  project owning the walk (server-side anchor for guards)
 * @param targetText plain-language goal of the roam
 * @param startUrl   entry URL frozen at dispatch time
 * @param status     run lifecycle state as recorded by the walk
 */
public record RoamRunInfoView(long runId, long projectId, String targetText,
                              String startUrl, String status) {
}
