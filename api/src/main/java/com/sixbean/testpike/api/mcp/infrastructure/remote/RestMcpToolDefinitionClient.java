package com.sixbean.testpike.api.mcp.infrastructure.remote;

import com.sixbean.testpike.api.mcp.domain.component.McpToolDefinition;
import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Reads the external tool face from core's capability registry.
 *
 * <p>One door, one source: names, prose, schemas, scopes and write classes all come from the
 * registry rows, so adding, hiding or rewording a tool is an operator data edit - the api module
 * keeps no second list to fall out of step.
 */
@Component
public class RestMcpToolDefinitionClient implements Supplier<List<McpToolDefinition>> {

    private static final ParameterizedTypeReference<Response<List<McpToolDefinitionRemote>>> RESP_LIST =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient rest;

    public RestMcpToolDefinitionClient(
            @Value("${core.base-url:http://localhost:8083}") String coreBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl);
    }

    @Override
    public List<McpToolDefinition> get() {
        List<McpToolDefinitionRemote> rows = RestClientInvoker.call(
                rest, HttpMethod.GET, "/internal/mcp-tools/definitions", null, RESP_LIST, null);
        List<McpToolDefinition> out = new ArrayList<>();
        if (rows == null) {
            return out;
        }
        for (McpToolDefinitionRemote row : rows) {
            if (row.capabilityKey() == null || row.capabilityKey().isBlank()) {
                continue;
            }
            out.add(new McpToolDefinition(row.capabilityKey(), row.description(), row.writeTool(),
                    row.requiredScope(), row.inputSchemaJson()));
        }
        return out;
    }
}
