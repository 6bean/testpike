package com.sixbean.testpike.core.explore.api.dto;

/**
 * Read-door shape of the roam ledger row owning one explore session.
 * The admin bridge resolves the owning project from this view before any
 * close-loop action is forwarded, so a caller never states attribution itself.
 *
 * @param runId      the tp_roam_run row id the close-loop doors key on
 * @param projectId  project owning the walk (server-side anchor for guards)
 * @param targetText plain-language goal of the roam (prefix stripped at dispatch)
 * @param startUrl   entry URL frozen at dispatch time
 * @param status     run lifecycle state as recorded by the walk
 */
public record RoamRunInfoView(long runId, long projectId, String targetText,
                              String startUrl, String status) {
}
