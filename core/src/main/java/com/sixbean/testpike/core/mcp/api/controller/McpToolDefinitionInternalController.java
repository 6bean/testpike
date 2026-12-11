package com.sixbean.testpike.core.mcp.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.mcp.api.dto.McpToolRuntimeDefinitionView;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Internal door the external MCP face reads its tool list from.
 *
 * <p>Rendered from the capability registry joined with the tool rows, so adding, hiding or
 * rewording a tool is data work: the api module keeps no second list to keep in step.
 */
@RestController
@RequestMapping("/internal/mcp-tools")
public class McpToolDefinitionInternalController {

    private final McpCapabilityService mcpCapabilityService;

    public McpToolDefinitionInternalController(McpCapabilityService mcpCapabilityService) {
        this.mcpCapabilityService = mcpCapabilityService;
    }

    @GetMapping("/definitions")
    public Response<List<McpToolRuntimeDefinitionView>> definitions() {
        return Response.builderSuccess(mcpCapabilityService.listRuntimeDefinitions());
    }
}
