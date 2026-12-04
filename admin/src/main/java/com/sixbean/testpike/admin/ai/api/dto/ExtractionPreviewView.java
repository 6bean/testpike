package com.sixbean.testpike.admin.ai.api.dto;

import java.util.List;

/**
 *
 * @param reviewFlagThreshold Low-confidence review-flag threshold echo (single source =
 * core config key; clients must not hard-code a second value).
 * @param uncoveredChunkCount Pending coverage-ledger steps of this generation
 * (honest gap disclosure; 0 when nothing is tracked).
 * @param uncoveredChunkIds Chunk row ids behind the pending steps (ascending).
 * @param dimensionSuggestions Missing review dimensions of the whole preview,
 * echoed from core so the clickable chips render on the
 * user-facing channel (the mirror must not drop fields).
 * @param fidelity Fidelity ledger echo of the current generation (:
 * how much of the source the run actually read). Null
 * before the run lands its ledger row — the mirror
 * must not invent one.
 * @param uncoveredChunks Per-chunk reason rows of the pending coverage steps
 * ( segment A: the ledger's own note/evidence plus
 * chunk metadata). The mirror must not drop them — the
 * residual-gap banner answers "why" from these rows.
 * @param transcribeRoute Transcription leg that produced an image upload's text
 * (echoed from core, null for text documents and between
 * reparse generations). The mirror must not drop it — the
 * preview badge reads provenance through this field only.
 * @param assetCandidates Rows of the whole generation that read like element
 * or field statements rather than testable behaviour
 * (server-computed count). The mirror must not drop it — a
 * dropped count reads as zero and hides the hint forever.
 * @param mergeCandidateGroups Near-duplicate row groups of the whole generation
 * (candidate only; every member row stays in the preview).
 */
public record ExtractionPreviewView(long documentId, int status, String extractError,
                                    int page, int size, long total,
                                    List<ExtractionItemView> items,
                                    Double reviewFlagThreshold,
                                    int uncoveredChunkCount,
                                    List<Long> uncoveredChunkIds,
                                    List<String> dimensionSuggestions,
                                    List<ExtractionStageView> stageLedger,
                                    String lastActivityAt,
                                    ExtractionFidelityView fidelity,
                                    List<ExtractionGapView> uncoveredChunks,
                                    String transcribeRoute,
                                    int assetCandidates,
                                    List<ExtractionMergeGroupView> mergeCandidateGroups) {
}
