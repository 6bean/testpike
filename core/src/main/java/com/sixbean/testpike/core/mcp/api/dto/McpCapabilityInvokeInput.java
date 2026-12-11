package com.sixbean.testpike.core.mcp.api.dto;

import java.util.List;
import java.util.Map;

/**
 * Body of one key-addressed invoke call.
 *
 * <p>The capability key travels in the path, so the body carries only what the gate needs to
 * decide and to run: the declared arguments, the scopes the calling token presents, the project
 * pin of that token, and the acting identity the trusted chain already stamped. An absent field
 * means the caller supplied nothing; it never stands for a default that would widen the call.
 *
 * @param arguments value bag for a read capability, keyed by the field names its row declares
 * @param scope scopes the presented token carries
 * @param callerProjectId project pin of the token, null when the token is unrestricted
 * @param operatorId acting user stamped by the trusted chain
 * @param taskId dialog or agent task the call belongs to, used as the budget bucket
 */
public record McpCapabilityInvokeInput(Map<String, Object> arguments, List<String> scope,
                                       Long callerProjectId, Long operatorId, Long taskId) {
}
