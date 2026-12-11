package com.sixbean.testpike.core.mcp.domain.component;

/**
 * A capability registration draft, before the registry accepts it.
 *
 * <p>Deliberately plain values: the validator is the only place that decides whether
 * the shape is legal, so the draft carries no behaviour of its own.
 */
public record McpCapabilityDraft(String capabilityKey, String method, String path, String requestSchema,
                                 boolean writeFlag, String scope, String rbacDomain, String confirmMode,
                                 boolean idempotentRequired, String pageAnchor, String titleZh,
                                 String titleEn, String status) {
}
