package com.sixbean.testpike.aiservice.gen.domain.component;

import java.util.List;

/**
 * Outcome of one best-match pass between two title lists: for every entry of
 * the expected list the highest cosine against the other side, and the same
 * for every produced entry, both in input order. Kept as its own file (no
 * nested types in this repository) and as a passive value — deciding whether a
 * similarity counts as covered is the caller's rule, not this record's.
 *
 * @param expectedBest best cosine per expected title (empty when either list was empty)
 * @param producedBest best cosine per produced title (empty when either list was empty)
 */
public record PairwiseSimilarity(List<Double> expectedBest, List<Double> producedBest) {
}
