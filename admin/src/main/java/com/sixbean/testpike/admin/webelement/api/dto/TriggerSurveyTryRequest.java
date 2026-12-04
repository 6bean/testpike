package com.sixbean.testpike.admin.webelement.api.dto;

import java.util.Map;

/**
 * Pre-dispatch test body on the user-facing door: the same request picture as
 * the survey trigger. A page address answers exactly one request shape, so the
 * verb is a single value. Field names stay identical to the core input so the
 * Feign hop needs no renaming layer.
 */
public record TriggerSurveyTryRequest(Long projectId, String startUrl, String method,
                                      Map<String, String> headers, String bodyJson,
                                      Map<String, String> formFields, String authMode,
                                      String loginStateName, Boolean confirmProductionWrite) {
}
