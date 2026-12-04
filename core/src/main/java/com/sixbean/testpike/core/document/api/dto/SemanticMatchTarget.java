package com.sixbean.testpike.core.document.api.dto;

/**
 * One picture awaiting the semantic matching leg: the asset row id, the
 * structured summary the vision pass produced, and the harvest anchor heading
 * (may be null — the anchor channel already consumed it or found no match).
 * The retrieval leg reads these rows, turns the summary into chapter
 * candidates and books them back through the semantic-candidate door.
 */
public record SemanticMatchTarget(long imageId, String summary, String anchorHeading) {
}
