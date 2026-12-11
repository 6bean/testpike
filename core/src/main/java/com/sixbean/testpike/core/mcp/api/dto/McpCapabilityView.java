package com.sixbean.testpike.core.mcp.api.dto;

/**
 * One capability row as the registry read face renders it.
 *
 * @param capabilityKey stable capability name the agent channel addresses
 * @param writeFlag     true when the bound endpoint changes data
 * @param confirmMode   none / draft / confirm: how the capability settles before landing
 * @param status        active / deprecated / draft
 */
public record McpCapabilityView(Long id, String capabilityKey, String method, String path,
                                boolean writeFlag, String scope, String rbacDomain,
                                String confirmMode, boolean idempotentRequired, String pageAnchor,
                                String titleZh, String titleEn, String status, int sortNo) {
}
