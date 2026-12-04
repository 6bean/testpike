package com.sixbean.testpike.core.webelement.api.dto;

/**
 * Outcome of one survey try-it request: the answer family, the raw status code
 * (0 when nothing answered), the round trip time and the display line the
 * tail already carries. {@code authHeaderApplied} tells whether a login-state
 * credential header was attached and {@code maskedEntries} how many stored
 * header values were withheld because they were masked at storage.
 *
 * <p>{@code guidanceKey} names the stable locale key and {@code guidance} the
 * ready sentence that tells the operator why the request did not pass and
 * where to fix it; {@code authRetried} says that an expired credential was
 * retried once with a freshly read secret before the verdict stands.
 */
public record SurveyProbeView(Long projectId, long sessionId, String method, String url, String family,
                              int statusCode, long elapsedMillis, String summary,
                              boolean authHeaderApplied, int maskedEntries,
                              String guidanceKey, String guidance, boolean authRetried) {
}
