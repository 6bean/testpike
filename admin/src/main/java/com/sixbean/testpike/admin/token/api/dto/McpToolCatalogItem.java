package com.sixbean.testpike.admin.token.api.dto;

/**
 * One registered MCP tool offered as a per-token allowlist option in the token
 * form.
 *
 * <p>Pure pass-through of the core tool registry (row joined with the granting
 * capability), so the dialog groups options by domain without holding a second
 * list on this side; the registry itself stays in core.
 *
 * @param capabilityKey stable tool name the agent channel addresses
 * @param description   operator-facing prose from the registry row
 * @param requiredScope token scope that must be granted to see the tool
 * @param writeTool     true when the bound endpoint changes data
 * @param confirmMode   none / draft / confirm: how a write settles before landing
 */
public record McpToolCatalogItem(String capabilityKey, String description, String requiredScope,
                                 boolean writeTool, String confirmMode) {
}
