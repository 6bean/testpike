package com.sixbean.testpike.admin.ai.api.dto;

/**
 * Reviewer supplement request of one confirmation-queue row (mirrors the core
 * ledger door verbatim; blank/null clears the stored supplement).
 *
 * @param supplement supplement text written by the reviewer
 */
public record ImageLinkSupplementRequest(String supplement) {
}
