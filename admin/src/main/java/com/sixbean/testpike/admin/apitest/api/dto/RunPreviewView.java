package com.sixbean.testpike.admin.apitest.api.dto;

/**
 * "What will be sent" preview of the editor's current form: the request trio
 * (method, final URL, headers, body) as one JSON text with credential-bearing
 * values masked, plus the assertion rows. Same field set as the recorded
 * exchange panel so one component renders both faces.
 */
public record RunPreviewView(String request, String assertions) {
}
