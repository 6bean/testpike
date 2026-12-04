package com.sixbean.testpike.core.behavior.api.dto;

import java.math.BigDecimal;

/**
 * Semantic reading of one golden pipeline replay: the same annotation set and
 * produced items are compared by embedding cosine instead of literal title
 * equality, so a paraphrase that says the same thing counts as covered. The
 * scoring owner is the replay executor that holds the repository's single
 * embedding source; this record carries its three percentages to the ledger,
 * where they are range-checked and stored next to — never in place of — the
 * exact rates. Absent means the semantic route was unavailable this round and
 * the verdict fell back to the exact reading (the gate then judges on exact
 * recall rather than pretending a semantic number exists).
 *
 * @param recallPercent share of annotation titles covered by a semantically
 *                      equivalent output title (percent, 2dp)
 * @param precisionPercent share of output items covered by a semantically
 *                      equivalent annotation title (percent, 2dp)
 * @param hallucinationPercent share of output items without an evidence anchor
 *                      (the anchor reading is axis-independent; carried here so
 *                      the semantic triple reads uniformly)
 */
public record GoldenPipelineSemanticRates(
        BigDecimal recallPercent,
        BigDecimal precisionPercent,
        BigDecimal hallucinationPercent) {
}
