package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Local core stand-in for the catalog suites: answers the config-value endpoint
 * from a mutable map (first key found in the request query wins, last put wins)
 * and an empty payload everywhere else. Environment-level stand-in only — no
 * business behavior is simulated here.
 */
final class ToolCatalogConfigStub implements AutoCloseable {

    private final HttpServer server;
    private final Map<String, String> config = new LinkedHashMap<>();

    private ToolCatalogConfigStub(HttpServer server) {
        this.server = server;
    }

    static ToolCatalogConfigStub start() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ToolCatalogConfigStub stub = new ToolCatalogConfigStub(server);
        server.createContext("/", stub::handle);
        server.start();
        return stub;
    }

    /** Drop every registered answer (per-test reset). */
    void reset() {
        config.clear();
    }

    /** Register or overwrite one config answer. */
    void put(String key, String value) {
        config.put(key, value);
    }

    String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body;
        if (exchange.getRequestURI().getPath().equals("/internal/configs/value")) {
            String query = URLDecoder.decode(exchange.getRequestURI().getQuery(), StandardCharsets.UTF_8);
            String value = "";
            for (Map.Entry<String, String> entry : config.entrySet()) {
                if (query.contains(entry.getKey())) {
                    value = entry.getValue();
                    break;
                }
            }
            body = "{\"code\":\"0\",\"msg\":\"ok\",\"data\":\"" + value + "\"}";
        } else {
            body = "{\"code\":\"0\",\"msg\":\"ok\",\"data\":null}";
        }
        byte[] out = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, out.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(out);
        }
    }
}
