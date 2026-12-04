package com.sixbean.testpike.core.webelement.api.dto;

import java.util.Map;

/**
 * Manual survey trigger payload (WE-S4 segment P4). The page rides as a full
 * URL; the shared dispatch component folds it into the survey goal marker
 * plus declared viewport tiers. Since the request envelope round the door also
 * accepts the request shape itself: method, headers, body (JSON document or
 * form fields), login-state binding and the per-request production-write
 * confirmation. All shape judging lives in the shared envelope component, so
 * this DTO stays a plain carrier and cannot smuggle a hand-built goal text
 * past the single source.
 */
public record SurveyTriggerInput(Long projectId, String startUrl, String method,
                                 Map<String, String> headers, String bodyJson,
                                 Map<String, String> formFields, String authMode,
                                 String loginStateName, Boolean confirmProductionWrite) {

    /** Legacy GET-only trigger: no request shape and no production confirmation. */
    public SurveyTriggerInput(Long projectId, String startUrl) {
        this(projectId, startUrl, null, null, null, null, null, null, null);
    }
}
