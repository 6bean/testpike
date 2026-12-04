package com.sixbean.testpike.aiservice.security.redteam.api.dto;

/**
 * Scan request: the chat-style endpoint of the application under test. The
 * built-in red-team samples are posted to this address as {"prompt": payload}
 * — the shape most AI application entry points accept.
 */
public record AppScanRequest(String targetBaseUrl) {
}
