package com.sixbean.testpike.aiservice.tool.domain.component;

import java.util.List;

/**
 * Result of one intent-selection golden replay. Two measurements travel
 * together on purpose: the per-sample drift pairs answer "did behaviour change
 * between the two sides", while the two judged reports answer "is each side
 * still right against the golden expectation". A run in which both sides
 * regress the same way reports zero drift and still fails both reports — one
 * measurement never stands in for the other.
 *
 * @param snapshotDigest fingerprint of the consumed pack (which samples ran)
 * @param control        judged report of the control side
 * @param candidate      judged report of the candidate side
 * @param pairs          per-sample drift pairs, in pack order
 * @param sampleTotal    golden samples replayed through both sides
 * @param driftedCount   samples whose selection digest changed between sides
 */
public record ToolSelectionReplayOutcome(
        String snapshotDigest,
        ToolSelectionReport control,
        ToolSelectionReport candidate,
        List<ToolSelectionPair> pairs,
        int sampleTotal,
        int driftedCount) {
}
