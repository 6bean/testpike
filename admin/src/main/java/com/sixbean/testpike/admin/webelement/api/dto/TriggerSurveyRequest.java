package com.sixbean.testpike.admin.webelement.api.dto;

import java.util.Map;

/**
 * Survey trigger body on the user-facing door (WE-S4 segment P4). projectId is
 * the project lens the caller selected in the header; the admin side treats
 * it as the routing value for the manage gate and forwards it to core.
 * <p>Field names stay identical to the core trigger input so the Feign hop
 * needs no renaming layer; the request shape itself is judged by the core
 * envelope component, not here.
 */
public record TriggerSurveyRequest(Long projectId, String startUrl, String method,
                                   Map<String, String> headers, String bodyJson,
                                   Map<String, String> formFields, String authMode,
                                   String loginStateName, Boolean confirmProductionWrite) {

    /** Legacy GET-only trigger kept for existing callers. */
    public TriggerSurveyRequest(Long projectId, String startUrl) {
        this(projectId, startUrl, null, null, null, null, null, null, null);
    }
}
