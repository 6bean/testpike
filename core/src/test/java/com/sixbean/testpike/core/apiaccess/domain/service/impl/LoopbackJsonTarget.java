package com.sixbean.testpike.core.apiaccess.domain.service.impl;

import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Shared loopback HTTP fixture for the api-access door suites (R40 single source).
 *
 * <p>Why this file exists: every read-door suite needs the same recording target — capture the
 * actual query string, method and request body, then answer with a JSON envelope the test
 * controls. Each suite that hand-wrote this block duplicated the same eight lines, so a fixture
 * change had to be chased across files; the suites now differ only in what they answer.
 */
final class LoopbackJsonTarget {

    private final HttpServer server;
    private final AtomicReference<String> answer = new AtomicReference<>("{}");
    private volatile String capturedQuery;
    private volatile String capturedMethod;
    private volatile String capturedBody;

    private LoopbackJsonTarget(HttpServer server) {
        this.server = server;
    }

    /** Starts the fixture on a free loopback port; callers close it in @AfterAll. */
    static LoopbackJsonTarget start() throws Exception {
        HttpServer created = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        LoopbackJsonTarget fixture = new LoopbackJsonTarget(created);
        created.createContext("/internal", exchange -> {
            fixture.capturedQuery = exchange.getRequestURI().getRawQuery();
            fixture.capturedMethod = exchange.getRequestMethod();
            fixture.capturedBody =
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] json = fixture.answer.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, json.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(json);
            }
        });
        created.start();
        return fixture;
    }

    /** Port the fixture listens on, for composing the door base URL. */
    int port() {
        return server.getAddress().getPort();
    }

    /** Envelope the next call will be answered with. */
    void answerWith(String json) {
        answer.set(json);
    }

    String query() {
        return capturedQuery;
    }

    String method() {
        return capturedMethod;
    }

    String requestBody() {
        return capturedBody;
    }

    /** Clears recordings so the next capture cannot be a leftover from the previous case. */
    void resetCaptured() {
        capturedQuery = null;
        capturedMethod = null;
        capturedBody = null;
    }

    void stop() {
        server.stop(0);
    }
}
