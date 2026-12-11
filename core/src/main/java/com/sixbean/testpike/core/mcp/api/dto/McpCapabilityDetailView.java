package com.sixbean.testpike.core.mcp.api.dto;

/**
 * One capability as the discovery face describes it: enough for an agent to decide
 * whether to call it and how to shape the call, without exposing how it is executed.
 *
 * @param capabilityKey      stable capability name the agent channel addresses
 * @param requestSchema      JSON schema of the request body, object root
 * @param writeFlag          true when the bound endpoint changes data
 * @param pageAnchor         front-end route that hosts the same action, null when the
 *                           capability has no dedicated page
 * @param idempotentRequired true when the caller must carry an idempotency key
 */
public record McpCapabilityDetailView(String capabilityKey, String method, String path, String requestSchema,
                                      boolean writeFlag, String scope, String rbacDomain, String confirmMode,
                                      boolean idempotentRequired, String pageAnchor,
                                      String titleZh, String titleEn) {
}
