package com.sixbean.testpike.api.mcp.infrastructure.remote;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The discovery client forwards only the arguments an agent actually passed, so the absent ones
 * reach this layer as nulls. These cases pin the wire shape of all three doors against a local
 * stub, because the failure mode of getting it wrong is an opaque "could not be answered" on a
 * call the agent needs most: listing everything with no arguments at all.
 */
class RestMcpCapabilityDiscoveryClientTest {

    private HttpServer server;
    private RestMcpCapabilityDiscoveryClient client;
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> queries = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/mcp-capabilities", exchange -> {
            paths.add(exchange.getRequestURI().getPath());
            String query = exchange.getRequestURI().getRawQuery();
            queries.add(query == null ? "" : query);
            byte[] body = ("{\"code\":\"0\",\"msg\":null,\"data\":{\"list\":[],\"total\":0,"
                    + "\"page\":1,\"pageSize\":20}}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        client = new RestMcpCapabilityDiscoveryClient(
                "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void listsWithNoArgumentsAtAll() {
        String json = client.serve("list_capabilities", Map.of(), List.of("mcp.case"));

        assertTrue(json.contains("\"list\""), json);
        assertEquals("/internal/mcp-capabilities", paths.get(0));
        assertEquals("scope=mcp.case", queries.get(0));
    }

    @Test
    void forwardsOnlyTheArgumentsThatWerePassed() {
        client.serve("list_capabilities", Map.of("page", 2, "pageSize", 50), List.of("mcp.case"));

        String query = queries.get(0);
        assertTrue(query.contains("page=2"), query);
        assertTrue(query.contains("pageSize=50"), query);
        assertTrue(query.contains("scope=mcp.case"), query);
        assertTrue(!query.contains("domain=") && !query.contains("keyword="), query);
    }

    @Test
    void searchesByKeywordAndDescribesOneKey() {
        client.serve("search_capabilities", Map.of("keyword", "case"), List.of("mcp.case"));
        client.serve("describe_capability", Map.of("capabilityKey", "create_case"), List.of("mcp.case"));

        assertEquals("/internal/mcp-capabilities/search", paths.get(0));
        assertTrue(queries.get(0).contains("keyword=case"), queries.get(0));
        assertEquals("/internal/mcp-capabilities/create_case", paths.get(1));
        assertEquals("scope=mcp.case", queries.get(1));
    }
}
