package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.ToolFcAssemblyRemoteItem;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hybrid catalog search: the meta-tool must reach a tool by its registered
 * keywords and by the tool-level description, not only by the name and the
 * input-schema description it matched before; and the {@code detail} argument
 * must let the model ask for names only, names plus descriptions, or the full
 * schema (the shipped default, so pre-existing callers keep today's shape).
 * <p>Config answers come from the local core stub (environment-level stand-in,
 * same posture as the deferred-assembly suite).
 */
class ToolCatalogHybridRetrievalTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static HttpServer server;
    private static FcToolCatalog catalog;
    private static volatile String defaultDetailAnswer = "";
    private static volatile String expandMaxAnswer = "8";

    @BeforeAll
    static void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ToolCatalogHybridRetrievalTest::handle);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        catalog = new FcToolCatalog(new CoreGateway(base), MAPPER);
    }

    @AfterAll
    static void stopStub() {
        server.stop(0);
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String body;
        if (path.equals("/internal/configs/value")) {
            String q = URLDecoder.decode(exchange.getRequestURI().getQuery(), StandardCharsets.UTF_8);
            String value = q.contains(FcToolCatalog.KEY_EXPAND_MAX) ? expandMaxAnswer
                    : q.contains(FcToolCatalog.KEY_DEFAULT_DETAIL) ? defaultDetailAnswer
                    : "";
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

    private static ToolFcAssemblyRemoteItem item(long id, String name, String schemaDesc,
                                                 String keywordsJson, String description) {
        String schema = "{\"type\":\"object\",\"description\":\"" + schemaDesc + "\"}";
        return new ToolFcAssemblyRemoteItem(id, name, 2, 1, schema, 5000, false, null,
                description, keywordsJson);
    }

    private static List<ToolFcAssemblyRemoteItem> pool() {
        return List.of(
                item(1, "tool_alpha", "reads the case grid", "[\"export\",\"report\"]",
                        "Export case rows to a workbook"),
                item(2, "tool_beta", "writes notes", "[]", "Append a note to a case"),
                item(3, "tool_gamma_export", "unrelated helper", "[]", "Gamma helper"));
    }

    /** A registered keyword reaches a tool whose name and schema never mention it. */
    @Test
    void keywordHitReachesToolTheSubstringMissed() {
        FcCatalogSearchOutcome res = catalog.execute("{\"query\":\"report\"}", pool());
        assertTrue(res.success());
        assertEquals(1, res.expandedTools().size(), "keyword hit expands exactly the owner tool");
        assertEquals("tool_alpha", res.expandedTools().get(0).function().name());
    }

    /** The tool-level description is searchable, not just the schema description. */
    @Test
    void toolDescriptionIsSearchable() {
        FcCatalogSearchOutcome res = catalog.execute("{\"query\":\"workbook\"}", pool());
        assertTrue(res.success());
        assertTrue(res.content().contains("tool_alpha"),
                "word present only in the tool description must still find the tool");
        assertFalse(res.content().contains("tool_beta"));
    }

    /** Name hits outrank keyword and description-only hits under a tight cap. */
    @Test
    void nameHitRanksAboveDescriptionOnlyHit() {
        expandMaxAnswer = "1";
        try {
            FcCatalogSearchOutcome res = catalog.execute("{\"query\":\"export\"}", pool());
            assertEquals(1, res.expandedTools().size(), "cap respected");
            assertEquals("tool_gamma_export", res.expandedTools().get(0).function().name(),
                    "name match must outrank description/keyword matches");
        } finally {
            expandMaxAnswer = "8";
        }
    }

    /** detail=name answers with names only and mounts nothing. */
    @Test
    void detailNameReturnsTextWithoutMounting() {
        FcCatalogSearchOutcome res = catalog.execute("{\"query\":\"workbook\",\"detail\":\"name\"}", pool());
        assertTrue(res.success());
        assertTrue(res.content().contains("tool_alpha"));
        assertFalse(res.content().contains("reads the case grid"),
                "name tier must not carry the schema text");
        assertTrue(res.expandedTools().isEmpty(), "name tier mounts no definition");
    }

    /** detail=desc answers with the tool description and mounts nothing. */
    @Test
    void detailDescCarriesToolDescription() {
        FcCatalogSearchOutcome res = catalog.execute("{\"query\":\"workbook\",\"detail\":\"desc\"}", pool());
        assertTrue(res.success());
        assertTrue(res.content().contains("Export case rows to a workbook"));
        assertTrue(res.expandedTools().isEmpty(), "desc tier mounts no definition");
    }

    /** Omitted detail = configured default; shipped default keeps the schema tier. */
    @Test
    void omittedDetailUsesConfiguredDefault() {
        defaultDetailAnswer = "name";
        try {
            FcCatalogSearchOutcome named = catalog.execute("{\"query\":\"workbook\"}", pool());
            assertTrue(named.expandedTools().isEmpty(), "configured default name tier mounts nothing");
        } finally {
            defaultDetailAnswer = "";
        }
        FcCatalogSearchOutcome shipped = catalog.execute("{\"query\":\"workbook\"}", pool());
        assertEquals(1, shipped.expandedTools().size(),
                "shipped default stays the schema tier so existing wiring is unchanged");
    }

    /** An unknown detail value falls back to the configured default (never throws). */
    @Test
    void unknownDetailFallsBackToDefault() {
        FcCatalogSearchOutcome res = catalog.execute("{\"query\":\"workbook\",\"detail\":\"bogus\"}", pool());
        assertTrue(res.success());
        assertEquals(1, res.expandedTools().size(), "unknown tier degrades to the schema default");
    }

    /** Zero hits stay an honest empty answer, never a failure. */
    @Test
    void zeroHitStaysHonest() {
        FcCatalogSearchOutcome res = catalog.execute("{\"query\":\"zzzz-none\"}", pool());
        assertTrue(res.success());
        assertTrue(res.expandedTools().isEmpty());
        assertTrue(res.content().contains("apiAccess.catalog"));
    }
}
