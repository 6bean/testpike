package com.sixbean.testpike.aiservice.gen.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.support.CoreStubHttp;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prototype-conformance raw-material bridge contracts (stage-2 plane):
 * gate off = ZERO outbound calls and the legacy prompt shape; a requirement
 * without linked prototype cards never probes the doors; confirmed ledger
 * rows of a matched page render the three material families (component
 * diff / field-validation / navigation) with element names copied verbatim;
 * prototype-candidate rows (state!=1) are defensively dropped and can never
 * act as the diff baseline; cards with no measured mapping answer the honest
 * guidance line (menu literals + hot key) instead of an invented comparison;
 * a failing door degrades to the empty segment (fail-soft, generation never
 * blocks).
 * <p>Transport = real loopback HTTP via {@link CoreStubHttp} (environment
 * stand-in for core, not a business mock). Two business doors are routed
 * here, so the fixture is a hand-built dual-route server
 * ({@code GenTestFixtures.startBridgeStub} only ever carries one).
 */
class PrototypeConformanceBridgeTest {

    private static final String DIGEST_PATH = "/internal/documents/image-digests/by-requirement";
    private static final String LEDGER_PATH = "/internal/web-elements/prompt-summary";
    private static final String LOGIN_PAGE = "localhost:8682/#/login";
    private static final List<String> GOTO_LOGIN = List.of("http://localhost:8682/#/login");

    private HttpServer server;
    private final List<String> seenPaths = new CopyOnWriteArrayList<>();
    private final int[] callCounts = new int[2];
    /** Stub payload knobs; set per test before the call under test. */
    private volatile String configEnabled = null;
    private volatile String digestJson = "[]";
    private volatile String ledgerJson = "[]";
    private volatile boolean ledgerFails = false;
    /** Raw query string of the last prompt-summary read (door-shape asserts). */
    private volatile String lastLedgerQuery = "";

    @BeforeEach
    void startStub() throws IOException {
        server = CoreStubHttp.startServer(exchange -> {
            String path = URLDecoder.decode(exchange.getRequestURI().getPath(),
                    StandardCharsets.UTF_8);
            seenPaths.add(path);
            if (path.startsWith(DIGEST_PATH)) {
                callCounts[0]++;
                reply(exchange, digestJson);
                return;
            }
            if (path.startsWith(LEDGER_PATH)) {
                callCounts[1]++;
                lastLedgerQuery = exchange.getRequestURI().getQuery() == null
                        ? "" : exchange.getRequestURI().getQuery();
                if (ledgerFails) {
                    exchange.sendResponseHeaders(500, -1);
                    exchange.close();
                    return;
                }
                reply(exchange, ledgerJson);
                return;
            }
            if (path.startsWith("/internal/configs/value")) {
                String query = URLDecoder.decode(
                        exchange.getRequestURI().getQuery() == null ? ""
                                : exchange.getRequestURI().getQuery(), StandardCharsets.UTF_8);
                String key = "";
                for (String part : query.split("&")) {
                    if (part.startsWith("key=")) {
                        key = part.substring("key=".length());
                    }
                }
                reply(exchange, PrototypeConformanceBridge.KEY_ENABLED.equals(key)
                        && configEnabled != null ? "\"" + configEnabled + "\"" : "null");
                return;
            }
            reply(exchange, "null");
        });
    }

    private static void reply(com.sun.net.httpserver.HttpExchange exchange, String data)
            throws IOException {
        CoreStubHttp.respondRawJson(exchange, "{\"code\":\"0\",\"data\":" + data + "}");
    }

    @AfterEach
    void stopStub() {
        CoreStubHttp.shutdown(server);
    }

    private PrototypeConformanceBridge bridge() {
        return new PrototypeConformanceBridge(new CoreGateway(CoreStubHttp.baseUrl(server)));
    }

    private int totalBusinessCalls() {
        return callCounts[0] + callCounts[1];
    }

    private static String card(long imageId, String heading, String summary) {
        return "{\"chunkId\":9001,\"imageId\":" + imageId
                + ",\"anchorHeading\":\"" + heading + "\""
                + ",\"summary\":\"" + summary + "\""
                + ",\"confidence\":0.9,\"channel\":\"anchor\"}";
    }

    /** One ledger row with an explicit state value (door answers state=1). */
    private static String element(String name, String pageKey, String css, int state) {
        return "{\"name\":\"" + name + "\",\"pageKey\":\"" + pageKey
                + "\",\"state\":" + state
                + ",\"anchors\":[{\"type\":\"css\",\"value\":\"" + css + "\"}]}";
    }

    @Test
    void gateOffMeansZeroOutboundCallsAndEmptySegment() {
        configEnabled = "0";
        digestJson = "[" + card(12L, "登录页", "字段：loginUsername（必填）") + "]"; // no-cjk-keep: prompt corpus
        assertEquals("", bridge().conformanceSegment(3L, 7L, GOTO_LOGIN, 2L),
                "explicit 0 restores the legacy prompt shape");
        assertEquals(0, totalBusinessCalls(), "gate off must never burn either door");
    }

    @Test
    void nullAnchorIsZeroOutboundCalls() {
        assertEquals("", bridge().conformanceSegment(null, 7L, GOTO_LOGIN, 2L));
        assertEquals("", bridge().conformanceSegment(3L, null, GOTO_LOGIN, 2L));
        assertEquals(0, totalBusinessCalls(), "no anchor = no door probe at all");
    }

    @Test
    void requirementWithoutLinkedCardsIsSilentNoiseZero() {
        digestJson = "[]";
        ledgerJson = "[" + element("提交按钮", LOGIN_PAGE, "#submitBtn", 1) + "]"; // no-cjk-keep: prompt corpus
        assertEquals("", bridge().conformanceSegment(3L, 7L, GOTO_LOGIN, 2L),
                "no linked picture = the conformance family simply is not produced");
        assertEquals(0, callCounts[1], "no picture anchor = no measured read either");
    }

    @Test
    void matchedPageRendersTheThreeMaterialFamiliesWithVerbatimNames() {
        digestJson = "[" + card(12L, "登录页", // no-cjk-keep: prompt corpus
                "页面：登录页\\n字段：loginUsername（必填）、captchaInput" // no-cjk-keep: prompt corpus
                        + "\\n校验：密码不少于8位\\n导航：顶部菜单「注册」入口") + "]"; // no-cjk-keep: prompt corpus
        ledgerJson = "[" + element("loginUsername", LOGIN_PAGE, "#loginUsername", 1) + ","
                + element("extraAdsBanner", LOGIN_PAGE, "#adsBanner", 1) + "]";
        String segment = bridge().conformanceSegment(3L, 7L, GOTO_LOGIN, 2L);
        assertTrue(segment.contains(PrototypeConformanceBridge.SEGMENT_ANCHOR),
                "title anchor is the assertion surface");
        assertTrue(segment.contains("组件差异"), // no-cjk-keep: prompt corpus
                "component-list diff family is named");
        assertTrue(segment.contains("仅原型：captchaInput"), // no-cjk-keep: prompt corpus
                "prototype-only control is named verbatim");
        assertTrue(segment.contains("仅实测：extraAdsBanner"), // no-cjk-keep: prompt corpus
                "measured-only element is named verbatim");
        assertFalse(segment.contains("仅原型：loginUsername"), // no-cjk-keep: prompt corpus
                "an identifier present on both sides never lands in an only-list");
        assertTrue(segment.contains("字段校验原料"), // no-cjk-keep: prompt corpus
                "field-validation family is named");
        assertTrue(segment.contains("密码不少于8位"), // no-cjk-keep: prompt corpus
                "validation hint rides the segment");
        assertTrue(segment.contains("导航原料"), // no-cjk-keep: prompt corpus
                "navigation family is named");
        assertTrue(segment.contains("注册"), // no-cjk-keep: prompt corpus
                "navigation hint rides the segment");
        assertTrue(segment.contains("仅核对页面可达"), // no-cjk-keep: prompt corpus
                "the measured side carries no per-page navigation edges — honest note");
        assertTrue(segment.contains("原型符合性"), // no-cjk-keep: prompt corpus
                "instruction names the conformance case family");
    }

    @Test
    void candidateRowsAreNeverTheDiffBaseline() {
        digestJson = "[" + card(12L, "登录页", "字段：loginUsername") + "]"; // no-cjk-keep: prompt corpus
        ledgerJson = "[" + element("protoGhost", LOGIN_PAGE, "#ghost", 0) + "]";
        // The confirmed door answers state=1 rows; a drifted or hand-rolled
        // answer that smuggles a state=0 candidate must be dropped
        // defensively — a prototype candidate can never act as the measured
        // baseline (cross-doc generation red line inherited).
        String segment = bridge().conformanceSegment(3L, 7L, GOTO_LOGIN, 2L);
        assertFalse(segment.contains("protoGhost"),
                "state=0 rows never reach the measured side of the diff");
        assertTrue(segment.contains(PrototypeConformanceBridge.GUIDANCE_ANCHOR),
                "all rows dropped = the honest no-mapping guidance line");
    }

    @Test
    void noMeasuredMappingAnswersHonestGuidanceNotInvention() {
        digestJson = "[" + card(12L, "登录页", "字段：loginUsername（必填）") + "]"; // no-cjk-keep: prompt corpus
        ledgerJson = "[]";
        String segment = bridge().conformanceSegment(3L, 7L, GOTO_LOGIN, 2L);
        assertTrue(segment.contains(PrototypeConformanceBridge.GUIDANCE_ANCHOR),
                "cards without a measured page answer the guidance line");
        assertTrue(segment.contains("页面元素库"), // no-cjk-keep: prompt corpus
                "guidance names the ledger menu literal");
        assertTrue(segment.contains("测绘"), // no-cjk-keep: prompt corpus
                "guidance names the survey entry");
        assertTrue(segment.contains(PrototypeConformanceBridge.KEY_ENABLED),
                "guidance names the hot key literal (error-guidance element three)");
        assertFalse(segment.contains("组件差异"), // no-cjk-keep: prompt corpus
                "no mapping = zero diff material, never an invented comparison");
    }

    @Test
    void pageKeyReadIsConfirmedOnlyDoorShape() {
        digestJson = "[" + card(12L, "登录页", "字段：loginUsername") + "]"; // no-cjk-keep: prompt corpus
        ledgerJson = "[" + element("loginUsername", LOGIN_PAGE, "#loginUsername", 1) + "]";
        bridge().conformanceSegment(3L, 7L, GOTO_LOGIN, 2L);
        assertTrue(seenPaths.stream().anyMatch(p -> p.startsWith(LEDGER_PATH)));
        assertTrue(lastLedgerQuery.contains("limit="), "the ledger read carries the row cap");
        assertFalse(lastLedgerQuery.contains("prototypeLimit="),
                "prototype candidates must never widen the baseline read");
    }

    @Test
    void doorFailureDegradesToEmptySegmentNeverBlocksGeneration() {
        digestJson = "[" + card(12L, "登录页", "字段：loginUsername") + "]"; // no-cjk-keep: prompt corpus
        ledgerFails = true;
        assertEquals("", bridge().conformanceSegment(3L, 7L, GOTO_LOGIN, 2L),
                "fail-soft: a broken ledger door keeps the legacy bytes");
    }
}
