package com.sixbean.testpike.core.webelement.api.dto;

/**
 * Acknowledgement of one dispatched page survey: the explore session id the
 * candidate pool will land under, the surveyed url and the judged request
 * method echoed back so the page can name the object in its success feedback.
 */
public record SurveyResultView(Long sessionId, String startUrl, String method) {

    /** Legacy answer shape (plain GET survey) kept for existing callers. */
    public SurveyResultView(Long sessionId, String startUrl) {
        this(sessionId, startUrl, null);
    }
}
