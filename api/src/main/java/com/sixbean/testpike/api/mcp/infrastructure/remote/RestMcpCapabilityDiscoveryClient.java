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

import java.util.List;
import java.util.Map;

/**
 * Reads core's discovery doors: the capability registry answers what a token may address, one page
 * at a time, by keyword, or one entry in full.
 *
 * <p>Routes are named once here, next to the registry rows that declare the same paths, so the
 * family has a single dispatch point. Every call forwards the token's own scopes as repeated
 * {@code scope} parameters - core intersects on them, so asking never widens access.
 */
@Component
public class RestMcpCapabilityDiscoveryClient implements McpCapabilityDiscoveryClient {

    static final String TOOL_LIST = "list_capabilities";
    static final String TOOL_SEARCH = "search_capabilities";
    static final String TOOL_DESCRIBE = "describe_capability";

    private static final String DOOR = "/internal/mcp-capabilities";
    private static final String SCOPE_PARAM = "scope";

    private static final ParameterizedTypeReference<Response<JsonNode>> RESP_NODE =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient rest;

    public RestMcpCapabilityDiscoveryClient(
            @Value("${core.base-url:http://localhost:8083}") String coreBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl);
    }

    @Override
    public String serve(String capabilityKey, Map<String, Object> arguments, List<String> scopes) {
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        return switch (capabilityKey) {
            case TOOL_LIST -> get(DOOR, params(
                    "domain", text(args, "domain"),
                    "keyword", text(args, "keyword"),
                    "page", text(args, "page"),
                    "pageSize", text(args, "pageSize")), scopes);
            case TOOL_SEARCH -> get(DOOR + "/search", params(
                    "keyword", text(args, "keyword")), scopes);
            case TOOL_DESCRIBE -> get(DOOR + "/" + text(args, "capabilityKey"), params(), scopes);
            default -> throw new IllegalArgumentException(
                    "Discovery dispatch has no route for capability key " + capabilityKey);
        };
    }

    private String get(String path, Map<String, String> params, List<String> scopes) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromPath(path);
        params.forEach((name, value) -> {
            if (value != null && !value.isBlank()) {
                builder.queryParam(name, value);
            }
        });
        if (scopes != null) {
            scopes.stream()
                    .filter(scope -> scope != null && !scope.isBlank())
                    .forEach(scope -> builder.queryParam(SCOPE_PARAM, scope));
        }
        JsonNode payload = RestClientInvoker.call(rest, HttpMethod.GET,
                builder.build().encode().toUriString(), null, RESP_NODE, null);
        return payload == null ? "" : payload.toString();
    }

    /**
     * Name/value pairs with the absent ones dropped. A discovery call supplies only the arguments
     * the agent passed, so most slots are null on every round trip; an immutable map built with
     * the absent values in place would refuse to be constructed at all, which turned a plain
     * "list everything" call into an opaque execution failure.
     */
    private static Map<String, String> params(String... namesAndValues) {
        Map<String, String> params = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < namesAndValues.length; i += 2) {
            if (namesAndValues[i + 1] != null) {
                params.put(namesAndValues[i], namesAndValues[i + 1]);
            }
        }
        return params;
    }

    private static String text(Map<String, Object> args, String name) {
        Object value = args.get(name);
        return value == null ? null : String.valueOf(value);
    }
}
