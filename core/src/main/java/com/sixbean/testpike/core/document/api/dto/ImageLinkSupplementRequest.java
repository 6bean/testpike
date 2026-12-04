package com.sixbean.testpike.core.document.api.dto;

/**
 * Reviewer supplement of one picture behind a confirmation-queue row.
 *
 * @param supplement supplement text (blank/null clears the stored supplement);
 *                   the model summary is never rewritten by this door
 */
public record ImageLinkSupplementRequest(String supplement) {
}
