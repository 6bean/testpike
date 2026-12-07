package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Programmable OpenAI-compatible stub for the config-probe L2 fixtures:
 * one chat-completions face and one embeddings face, status/body/latency set
 * per scenario. The production HTTP client and serialization run untouched —
 * wire-level results here are genuine evidence (no provider-level mocking).
 */
class LlmProbeStubServer implements AutoCloseable {

    private final HttpServer server;
    private final AtomicInteger requestCount = new AtomicInteger();
    private volatile int status = 200;
    private volatile String body = "";
    private volatile long delayMs = 0;
    private volatile String lastRequestBody;

    LlmProbeStubServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/", this::handle);
        server.start();
    }

    /** OpenAI-compatible base url ({@code http://127.0.0.1:port/v1}). */
    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    void respondWith(int status, String body) {
        this.status = status;
        this.body = body;
        this.delayMs = 0;
    }

    /** Serve the body only after the delay (drives the timeout scenario). */
    void respondAfter(int status, String body, long delayMs) {
        this.status = status;
        this.body = body;
        this.delayMs = delayMs;
    }

    int requestCount() {
        return requestCount.get();
    }

    /** Body of the most recent served call (wire evidence for shape asserts). */
    String lastRequestBody() {
        return lastRequestBody;
    }

    private void handle(HttpExchange exchange) throws IOException {
        lastRequestBody = new String(exchange.getRequestBody().readAllBytes(),
                StandardCharsets.UTF_8);
        requestCount.incrementAndGet();
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        String contentType = status == 200
                && exchange.getRequestURI().getPath().endsWith("/chat/completions")
                ? "text/event-stream" : "application/json";
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, payload.length == 0 ? -1 : payload.length);
        if (payload.length > 0) {
            exchange.getResponseBody().write(payload);
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
