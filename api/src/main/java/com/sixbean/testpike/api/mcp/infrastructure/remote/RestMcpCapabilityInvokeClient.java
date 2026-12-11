package com.sixbean.testpike.api.mcp.infrastructure.remote;

import com.fasterxml.jackson.databind.JsonNode;
import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Posts one key-addressed call to core's single invoke door.
 *
 * <p>The route name lives here, next to the registry row that declares the same path, so the family
 * has a single dispatch point. Nothing about the read channel is reproduced on this side: the door
 * resolves, guards and runs, and this client only carries the answer back.
 */
@Component
public class RestMcpCapabilityInvokeClient implements McpCapabilityInvokeClient {

    private static final String DOOR = "/internal/mcp-capabilities/{capabilityKey}/invoke";

    private static final ParameterizedTypeReference<Response<JsonNode>> RESP_NODE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient rest;

    public RestMcpCapabilityInvokeClient(
            @Value("${core.base-url:http://localhost:8083}") String coreBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl);
    }

    @Override
    public Invocation invoke(String capabilityKey, Map<String, Object> arguments, List<String> scopes,
                             Long callerProjectId, Long operatorId, Long taskId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("arguments", arguments == null ? Map.of() : arguments);
        if (scopes != null) {
            List<String> presented = scopes.stream()
                    .filter(scope -> scope != null && !scope.isBlank())
                    .toList();
            body.put("scope", presented);
        }
        if (callerProjectId != null) {
            body.put("callerProjectId", callerProjectId);
        }
        if (operatorId != null) {
            body.put("operatorId", operatorId);
        }
        if (taskId != null) {
            body.put("taskId", taskId);
        }
        JsonNode payload = RestClientInvoker.call(rest, HttpMethod.POST,
                UriComponentsBuilder.fromPath(DOOR).buildAndExpand(capabilityKey).encode()
                        .toUriString(),
                body, RESP_NODE, operatorId);
        if (payload == null) {
            throw new IllegalStateException("core returned an empty answer for " + capabilityKey);
        }
        JsonNode read = payload.get("readResult");
        return new Invocation(text(payload, "capabilityKey"), text(payload, "action"),
                text(payload, "message"), text(payload, "endpointKey"),
                read != null && !read.isNull() && read.path("served").asBoolean(false),
                read == null || read.isNull() ? null : text(read, "reason"),
                read == null || read.isNull() ? null : text(read, "dataJson"),
                read == null || read.isNull() ? null : parseRefusal(read.get("refusal")));
    }

    /**
     * Rebuild the keyed refusal core serialized (stable key plus positional parameters), or null
     * when the answer carries no key. Parameters ride as JSON values and keep their text form.
     */
    static com.sixbean.testpike.common.exception.RefusalKey parseRefusal(JsonNode node) {
        if (node == null || node.isNull() || !node.isObject()) {
            return null;
        }
        String key = node.path("key").asText("");
        if (key.isBlank()) {
            return null;
        }
        JsonNode params = node.path("params");
        if (!params.isArray()) {
            return com.sixbean.testpike.common.exception.RefusalKey.of(key);
        }
        Object[] values = new Object[params.size()];
        for (int index = 0; index < params.size(); index++) {
            JsonNode value = params.get(index);
            values[index] = value == null || value.isNull() ? null : value.asText();
        }
        return com.sixbean.testpike.common.exception.RefusalKey.of(key, values);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
