package com.sixbean.testpike.common.linkage;

/**
 * One grounding material row for a dialog turn: a saved object whose name the
 * question literally carries, plus a compact line naming everything that
 * object touches on the knowledge graph (multi-hop reach read, same kernel as
 * the unified graph door — no second traversal, no edge copy).
 * <p>An origin with no recorded reach produces no row at all: material here
 * is always backed by rows the graph really contains.
 *
 * @param originType bus token of the named origin object (case / requirement /
 *                   api_spec / web_element)
 * @param originId   origin row id (citation deep-link target within its kind)
 * @param projectId  owning project resolved by the kernel, never the caller
 * @param originLabel readable name of the origin (title / name as stored)
 * @param factText   one bounded line listing the reached objects per facet
 *                   (facets joined, labels inside a facet joined); the origin
 *                   row itself is never repeated in its own fact line
 */
public record LinkageGraphGroundingRow(String originType,
                                       long originId,
                                       long projectId,
                                       String originLabel,
                                       String factText) {
}
