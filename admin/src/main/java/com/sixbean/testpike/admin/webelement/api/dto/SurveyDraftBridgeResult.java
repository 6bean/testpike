package com.sixbean.testpike.admin.webelement.api.dto;

/**
 * Bridge mirror of the core answer that filed one try-it failure as a case
 * draft (field names follow the core record verbatim — the wire contract,
 * never an invented alias). {@code projectId} is resolved server-side from the
 * session row and consumed only by the membership gate before the answer
 * reaches the browser; {@code draftId} names the pending card the operator can
 * confirm through the generic door.
 */
public record SurveyDraftBridgeResult(Long projectId, long sessionId, long draftId,
                                      String method, String url) {
}
