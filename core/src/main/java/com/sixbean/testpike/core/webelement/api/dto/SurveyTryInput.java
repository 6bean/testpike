package com.sixbean.testpike.core.webelement.api.dto;

import java.util.Map;

/**
 * Pre-dispatch test payload of the survey dialog: the same request picture the
 * survey trigger carries. A page address answers exactly one request shape, so
 * the verb is a single value. Shape judging stays in the shared envelope
 * component, so this DTO is a plain carrier.
 */
public record SurveyTryInput(Long projectId, String startUrl, String method,
                             Map<String, String> headers, String bodyJson,
                             Map<String, String> formFields, String authMode,
                             String loginStateName, Boolean confirmProductionWrite) {
}
