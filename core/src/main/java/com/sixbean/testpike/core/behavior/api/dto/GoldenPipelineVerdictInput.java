package com.sixbean.testpike.core.behavior.api.dto;

import java.util.List;

/**
 * Request body for landing one golden pipeline replay verdict (the
 *  ablation-transfer entry): the replay caller ships the annotation titles and
 * the produced items, and the three rates plus the pass verdict are re-derived
 * server-side in {@link com.sixbean.testpike.core.behavior.domain.component.GoldenDriftGate}
 * — a caller cannot talk the ledger into a nicer number.
 *
 * @param templateDomain pipeline domain the replay measured (e.g. the doc-extract family)
 * @param templateName pipeline name within the domain
 * @param controlRef label of the control side of the comparison
 * @param candidateRef label of the candidate side (changed input) of the comparison
 * @param packName golden pack the annotation set came from
 * @param packVersion pinned pack version the replay was scored against
 * @param snapshotDigest sha-256 hex fingerprint of the replay inputs (watch watermark)
 * @param expectedTitles annotated titles of the golden pack
 * @param producedItems pipeline output items with their evidence-anchor flag
 * @param semanticRates embedding-based reading of the same pair lists, computed by the
 *                      replay executor that owns the embedding source; null when that
 *                      route was unavailable and the verdict falls back to exact recall
 * @param note optional audit note
 */
public record GoldenPipelineVerdictInput(
        String templateDomain,
        String templateName,
        String controlRef,
        String candidateRef,
        String packName,
        Integer packVersion,
        String snapshotDigest,
        List<String> expectedTitles,
        List<GoldenPipelineItem> producedItems,
        GoldenPipelineSemanticRates semanticRates,
        String note) {
}
