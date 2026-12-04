package com.sixbean.testpike.core.webelement.api.dto;

/**
 * Receipt of one try-it failure converted into a case draft: the project the
 * survey session belongs to, the draft ledger row id the operator can confirm
 * through the generic door, and the request line the card was built from.
 */
public record SurveyDraftView(Long projectId, long sessionId, long draftId, String method, String url) {
}
