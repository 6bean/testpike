package com.sixbean.testpike.common.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.ParameterizedTypeReference;
import com.sixbean.testpike.common.clientobject.Response;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The outbound hop must carry the request locale forward on X-Locale so the
 * downstream module renders the same language (admin -> core and api -> core
 * bridge calls). Outside any request context (scheduler threads) nothing is
 * attached — a thread-local absence must not masquerade as a locale choice.
 */
class RestClientInvokerLocaleTest {

    private static HttpServer server;
    private static int port;

    @BeforeAll
    static void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/echo-locale", exchange -> {
            String seen = exchange.getRequestHeaders().getFirst("X-Locale");
            byte[] body = ("{\"code\":\"0\",\"msg\":null,\"data\":\""
                    + (seen == null ? "" : seen) + "\",\"success\":true}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @AfterEach
    void clearLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    private String forward() {
        var rest = RestClientInvoker.defaultRestClient("http://127.0.0.1:" + port);
        return RestClientInvoker.call(rest, org.springframework.http.HttpMethod.GET,
                "/echo-locale", null,
                new ParameterizedTypeReference<Response<String>>() {
                }, null);
    }

    @Test
    void requestLocaleIsCarriedOnEveryOutboundCall() {
        LocaleContextHolder.setLocale(Locale.US);
        assertEquals("en-US", forward());
        LocaleContextHolder.setLocale(Locale.SIMPLIFIED_CHINESE);
        assertEquals("zh-CN", forward());
    }

    @Test
    void noContextAttachesNothing() {
        assertEquals("", forward());
    }
}
