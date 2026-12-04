package com.sixbean.testpike.admin.webelement.api.dto;

/**
 * Bridge mirror of the core try-one-request answer of a survey session
 * (field names follow the core record verbatim — the wire contract, never an
 * invented alias). {@code projectId} is resolved server-side from the session
 * row and consumed only by the membership gate before the row reaches the
 * browser; {@code statusCode} is 0 when nothing answered and
 * {@code maskedEntries} counts stored header values withheld because they were
 * masked at storage. {@code guidanceKey} names the stable locale key,
 * {@code guidance} carries the ready fix sentence and {@code authRetried}
 * says an expired credential was retried once before the verdict stands —
 * all three are mirrored verbatim from core, never re-derived here.
 */
public record SurveyProbeBridgeResult(Long projectId, long sessionId, String method, String url,
                                      String family, int statusCode, long elapsedMillis,
                                      String summary, boolean authHeaderApplied,
                                      int maskedEntries, String guidanceKey, String guidance,
                                      boolean authRetried) {
}
