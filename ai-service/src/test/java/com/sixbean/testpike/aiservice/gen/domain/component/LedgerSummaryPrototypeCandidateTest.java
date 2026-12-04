package com.sixbean.testpike.aiservice.gen.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import com.sixbean.testpike.aiservice.support.CoreStubHttp;
import com.sixbean.testpike.aiservice.support.GenTestFixtures;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prototype-candidate folding contracts (ledger summary extension): confirmed-only
 * ledgers keep today's prompt bytes; state=0 prototype rows render after the
 * reference instruction under their own honest anchor with the unmeasured mark;
 * the candidate gate off keeps the door request byte-identical to the legacy
 * shape (no prototypeLimit segment at all).
 * <p>Transport = real loopback HTTP via {@link CoreStubHttp} (environment
 * stand-in for core, not a business mock).
 */
class LedgerSummaryPrototypeCandidateTest {

    private HttpServer server;
    private final List<String> seenPaths = new CopyOnWriteArrayList<>();
    private final AtomicInteger summaryCalls = new AtomicInteger();
    private volatile String configEnabled = null;
    private volatile String configProtoEnabled = null;
    private volatile String configProtoMaxRows = null;
    private volatile String summaryJson = "[]";

    @BeforeEach
    void startStub() throws IOException {
        server = GenTestFixtures.startBridgeStub(seenPaths,
                "/internal/web-elements/prompt-summary",
                () -> false, summaryCalls, () -> summaryJson,
                k -> switch (k) {
                    case WebElementLedgerSummaryBridge.KEY_ENABLED -> configEnabled;
                    case WebElementLedgerSummaryBridge.KEY_PROTO_ENABLED -> configProtoEnabled;
                    case WebElementLedgerSummaryBridge.KEY_PROTO_MAX_ROWS -> configProtoMaxRows;
                    default -> null;
                });
    }

    @AfterEach
    void stopStub() {
        CoreStubHttp.shutdown(server);
    }

    private WebElementLedgerSummaryBridge bridge() {
        return new WebElementLedgerSummaryBridge(
                new CoreGateway(CoreStubHttp.baseUrl(server)), new ObjectMapper());
    }

    private static String row(String name, int state, String css) {
        return "{\"name\":\"" + name + "\",\"pageKey\":\"https://shop.example.com/p\""
                + ",\"state\":" + state
                + ",\"anchors\":[{\"type\":\"css\",\"value\":\"" + css + "\"}]}";
    }

    @Test
    void confirmedOnlyLedgerKeepsTheLegacySegmentShape() {
        summaryJson = "[" + row("登录按钮", 1, "#login") + "]";
        String segment = bridge().summarySegment(1L, 2L);
        assertTrue(segment.startsWith(WebElementLedgerSummaryBridge.SEGMENT_ANCHOR));
        assertFalse(segment.contains(WebElementLedgerSummaryBridge.PROTO_SEGMENT_ANCHOR),
                "no candidates present = no prototype block at all");
        assertTrue(WebElementLedgerSummaryBridge
                .prototypeCandidateNames(segment).isEmpty());
    }

    @Test
    void prototypeRowsRenderTheirOwnUnmeasuredBlock() {
        summaryJson = "[" + row("登录按钮", 1, "#login") + ","
                + row("原型提交钮", 0, "#proto-submit") + "]";
        String segment = bridge().summarySegment(1L, 2L);
        assertTrue(segment.contains(WebElementLedgerSummaryBridge.PROTO_SEGMENT_ANCHOR));
        assertTrue(segment.contains("原型提交钮"));
        assertTrue(segment.contains("未实测"),
                "candidate rows must carry the honest unmeasured wording");
        int anchorAt = segment.indexOf(WebElementLedgerSummaryBridge.PROTO_SEGMENT_ANCHOR);
        assertTrue(anchorAt > segment.indexOf(WebElementLedgerSummaryBridge.SEGMENT_ANCHOR),
                "the confirmed block keeps the leading prompt prefix");
        assertEquals(List.of("原型提交钮"),
                WebElementLedgerSummaryBridge.prototypeCandidateNames(segment),
                "confirmed names never leak into the candidate parser");
    }

    @Test
    void candidateGateOffKeepsTheDoorRequestLegacyBytes() {
        configProtoEnabled = "0";
        summaryJson = "[" + row("原型提交钮", 0, "#proto-submit") + "]";
        String segment = bridge().summarySegment(1L, 2L);
        assertFalse(segment.contains(WebElementLedgerSummaryBridge.PROTO_SEGMENT_ANCHOR),
                "explicit 0 restores the confirmed-only prompt even if rows drift in");
        assertTrue(seenPaths.stream().noneMatch(p -> p.contains("prototypeLimit")),
                "gate off must not widen the door request");
    }

    /**
     * Candidates-only ledger (fresh picture project: the booking doors have
     * filled the library, no human has confirmed anything yet): the honest
     * candidate block still ships — the earlier confirmed-row prerequisite
     * made the whole candidate plane unreachable exactly in this shape, so
     * the model had no element to reference and the unmeasured-mark floor
     * could never be met.
     */
    @Test
    void candidatesOnlyLedgerStillShipsThePrototypeBlock() {
        summaryJson = "[" + row("原型提交钮", 0, "#proto-submit") + "]";
        String segment = bridge().summarySegment(1L, 2L);
        assertTrue(segment.startsWith(WebElementLedgerSummaryBridge.PROTO_SEGMENT_ANCHOR),
                "the candidate block stands on its own without confirmed rows");
        assertTrue(segment.contains("未实测"));
        assertEquals(List.of("原型提交钮"),
                WebElementLedgerSummaryBridge.prototypeCandidateNames(segment));
        assertTrue(segment.contains("引用候选规则"),
                "the reference rule rides the standalone block too");
    }

    /** Un-renderable candidate rows (no anchors) keep the empty segment. */
    @Test
    void candidateOnlyLedgerWithoutAnchorsStillAnswersEmpty() {
        summaryJson = "[{\"name\":\"坏行\",\"state\":0,\"anchors\":[]}]";
        assertEquals("", bridge().summarySegment(1L, 2L),
                "rows that cannot render keep the legacy no-segment bytes");
    }
}
