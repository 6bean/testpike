package com.sixbean.testpike.core.mcp.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityDetailView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityPageView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityResolveView;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityView;
import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeResolution;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Internal door the agent channel uses to learn what it may address today.
 *
 * <p>The three answers come from the capability registry rows, so a capability added or
 * hidden there shows up here without a second list to keep in step. The caller passes the
 * scopes its token carries; every entry narrows the answer to that intersection, and an
 * empty set addresses nothing.
 */
@RestController
@RequestMapping("/internal/mcp-capabilities")
public class McpCapabilityDiscoveryInternalController {

    private final McpCapabilityService mcpCapabilityService;

    public McpCapabilityDiscoveryInternalController(McpCapabilityService mcpCapabilityService) {
        this.mcpCapabilityService = mcpCapabilityService;
    }

    @GetMapping
    public Response<McpCapabilityPageView> page(
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(name = "scope", required = false) List<String> scope) {
        return Response.builderSuccess(mcpCapabilityService.pageActive(domain, keyword, page, pageSize, scope));
    }

    @GetMapping("/{capabilityKey}/resolve")
    public Response<McpCapabilityResolveView> resolve(
            @PathVariable String capabilityKey,
            @RequestParam(name = "scope", required = false) List<String> scope,
            @RequestParam(required = false) Long callerProjectId) {
        return Response.builderSuccess(mcpCapabilityService.resolve(capabilityKey, scope, callerProjectId)
                .orElseGet(() -> McpCapabilityInvokeResolution.unknown(capabilityKey)));
    }

    @GetMapping("/search")
    public Response<List<McpCapabilityView>> search(
            @RequestParam(required = false) String keyword,
            @RequestParam(name = "scope", required = false) List<String> scope) {
        return Response.builderSuccess(mcpCapabilityService.search(keyword, scope));
    }

    @GetMapping("/{capabilityKey}")
    public Response<McpCapabilityDetailView> describe(
            @PathVariable String capabilityKey,
            @RequestParam(name = "scope", required = false) List<String> scope) {
        return mcpCapabilityService.describe(capabilityKey, scope)
                .map(Response::builderSuccess)
                .orElseThrow(() -> new ServiceException("capability not found or not granted:"
                        + " please check the key in the capability list, or call"
                        + " capability.search first")
                        .withMessageKey("mcp.capability.unknown", capabilityKey));
    }
}
