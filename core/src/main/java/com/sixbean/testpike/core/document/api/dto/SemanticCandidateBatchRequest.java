package com.sixbean.testpike.core.document.api.dto;

import java.util.List;

/**
 * Internal booking body of the semantic matching leg: one transcribed picture
 * plus the chapter candidates the retrieval pass ranked for it. The ledger
 * applies the confidence floor and the queue rules per pair, so the caller
 * never decides those thresholds itself.
 */
public record SemanticCandidateBatchRequest(long imageAssetId,
                                           List<SemanticCandidateItem> candidates) {
}
