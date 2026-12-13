package com.sixbean.testpike.aiservice.gen.api.dto;

import java.util.List;

/**
 * Stage0 scenario enumeration outcome . Carries the selection
 * preview the circle-selection step consumes, plus the deliberation-ring
 * accounting (rounds used, model segments burned, convergence verdict and the
 * residual disputes) so the preview can honestly surface non-converged lists
 * instead of silently self-certifying them.
 * <p>{@code expansionEnabled=false} no longer occurs on this side: the master
 * switch was retired and the ring always runs. The flag survives only for the
 * rolling-upgrade window (an older ai-service peer with the door still off)
 * and for historical ledger rows written back then.
 *
 * @param expansionEnabled whether stage0 expansion ran (false = legacy peer or legacy row)
 * @param scenarios surviving scenario items after the priority filter and cap
 * @param residualClaims disputes still open when the ring stopped (empty = converged)
 * @param roundsUsed deliberation rounds actually run
 * @param modelCalls ring model-call segments counted by the shared loop
 * @param converged true when the final draft verified with zero disputes
 */
public record ScenarioEnumerationResult(
        boolean expansionEnabled,
        List<ScenarioItem> scenarios,
        List<String> residualClaims,
        int roundsUsed,
        int modelCalls,
        boolean converged) {
}
