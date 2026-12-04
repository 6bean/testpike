package com.sixbean.testpike.core.webelement.domain.component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Immutable picture of one survey request: the method, the header table, the
 * body (JSON document or form fields, never both) and the login-state binding.
 * Two faces are kept apart on purpose:
 * <p>{@code headers}/{@code bodyJson}/{@code formFields} hold the submitted
 * values for the executor channel; {@code maskedJson} is the single value any
 * storage, event feed or export may carry — sensitive header values and
 * sensitive body fields are replaced there when the envelope is built, so no
 * other surface has to re-judge what is secret.
 * <p>Mutation safety: both maps are copied on construction, so a caller that
 * keeps its own map reference cannot change a stored snapshot afterwards.
 */
public record SurveyRequestSnapshot(String method, Map<String, String> headers, String bodyJson,
                                    Map<String, String> formFields, String authMode,
                                    String loginStateName, String maskedJson) {

    /** Login-state auth mode literal shared with the dispatcher (single source). */
    public static final String AUTH_MODE_LOGIN_STATE = "login-state";

    public SurveyRequestSnapshot {
        headers = headers == null ? Map.of() : Map.copyOf(headers);
        formFields = formFields == null ? Map.of() : Map.copyOf(formFields);
    }

    /** True when the request rides a captured login state. */
    public boolean loginStateBound() {
        return AUTH_MODE_LOGIN_STATE.equals(authMode);
    }

    /**
     * Outbound body of this snapshot: the JSON document verbatim, or the form
     * fields re-encoded as an urlencoded pair list. Null when the request
     * carries no body. One encoder serves the try-it door and the stored
     * envelope replay, so the two can never drift apart.
     */
    public String bodyText() {
        if (bodyJson != null && !bodyJson.isBlank()) {
            return bodyJson;
        }
        return encodeForm(formFields);
    }

    /** Urlencoded pair list of one form body; null when nothing is filled. */
    public static String encodeForm(Map<String, String> fields) {
        if (fields == null || fields.isEmpty()) {
            return null;
        }
        StringBuilder encoded = new StringBuilder();
        fields.forEach((name, value) -> {
            if (encoded.length() > 0) {
                encoded.append('&');
            }
            encoded.append(URLEncoder.encode(name == null ? "" : name, StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8));
        });
        return encoded.length() == 0 ? null : encoded.toString();
    }
}
