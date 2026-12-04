package com.sixbean.testpike.core.document.domain.component;

import com.sixbean.testpike.core.document.api.dto.ExtractionMergeGroup;

import java.util.List;

/**
 * Derived preview values of one extraction generation: the review-angle
 * suggestions, the asset-layer candidate count and the near-duplicate merge
 * groups. All three walk the whole item list, so the preview is served from
 * {@link ExtractionPreviewDerivedCache} instead of recomputing them on every
 * poll of the document preview page.
 */
public record ExtractionPreviewDerived(List<String> dimensionSuggestions,
                                       int assetLayerCandidates,
                                       List<ExtractionMergeGroup> mergeGroups) {
}
