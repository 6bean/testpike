package com.sixbean.testpike.core.webelement.api.dto;

/**
 * Acknowledgement of one pre-dispatch test run: the run token addresses the
 * process window the console follows, {@code projectId} is the owning segment
 * the read doors guard, and {@code method}/{@code url} echo the normalized
 * request picture so the result never restates it from the form.
 */
public record SurveyTryView(String runToken, Long projectId, String method, String url) {
}
