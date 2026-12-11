package com.sixbean.testpike.core.mcp.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityInvokeInput;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityInvokeView;
import com.sixbean.testpike.core.mcp.domain.service.McpCapabilityInvokeService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Single internal door for a key-addressed capability call.
 *
 * <p>The external agent channel posts the capability key here instead of composing a route of its
 * own: this door resolves the key through the registry, runs a read through the endpoint
 * pass-through channel and answers a data-changing capability with the tool route that carries its
 * confirmation obligations. One verb, one composition, so the read channel and its guards are
 * reached the same way from every entry.
 */
@RestController
@RequestMapping("/internal/mcp-capabilities")
public class McpCapabilityInvokeInternalController {

    private final McpCapabilityInvokeService invokeService;

    public McpCapabilityInvokeInternalController(McpCapabilityInvokeService invokeService) {
        this.invokeService = invokeService;
    }

    @PostMapping("/{capabilityKey}/invoke")
    public Response<McpCapabilityInvokeView> invoke(
            @PathVariable String capabilityKey,
            @RequestBody(required = false) McpCapabilityInvokeInput input) {
        McpCapabilityInvokeInput body = input == null
                ? new McpCapabilityInvokeInput(Map.of(), List.of(), null, null, null)
                : input;
        return Response.builderSuccess(invokeService.invoke(capabilityKey, body.arguments(),
                body.scope() == null ? List.of() : body.scope(), body.callerProjectId(),
                body.operatorId(), body.taskId()));
    }
}
