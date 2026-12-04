package com.sixbean.testpike.aiservice.llm.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatCompletionRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatMessage;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatResponseFormat;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;
import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolFunction;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmAuditRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmConfigBrief;
import com.sixbean.testpike.aiservice.llm.domain.LlmChatResult;
import com.sixbean.testpike.aiservice.llm.domain.service.impl.MockLlmProvider;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class LlmRetryFallbackTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    
    private static HttpServer server;
    private static String healthyUrl;
    private static final AtomicInteger requests = new AtomicInteger();
    private static volatile int failFirst = 0;
    
    private static volatile String lastRequestModel = null;
    
    private static volatile String lastRequestBody = null;

    @BeforeAll
    static void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", LlmRetryFallbackTest::handle);
        server.start();
        healthyUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    @AfterAll
    static void stopStub() {
        server.stop(0);
    }

    @BeforeEach
    void resetStub() {
        requests.set(0);
        failFirst = 0;
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        lastRequestBody = reqBody;
        try {
            lastRequestModel = MAPPER.readTree(reqBody).path("model").asText(null);
        } catch (Exception ignore) {
            lastRequestModel = null;
        }
        int n = requests.incrementAndGet();
        if (n <= failFirst) {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
            return;
        }
        LlmTestFixtures.respondJson(exchange, "fallback ok");
    }

    private static ChatCompletionRequest request() {
        return new ChatCompletionRequest("m", List.of(new ChatMessage("user", "hi")), null, null);
    }

    private static LlmEndpointConfig healthyEndpoint(String provider) {
        return new LlmEndpointConfig(provider, "m", "sk-test", healthyUrl, "chain");
    }

    
    private static LlmEndpointConfig deadEndpoint() {
        return new LlmEndpointConfig("dead-provider", "m", "sk-x", "http://127.0.0.1:1/v1", "project");
    }


    @Test
    void retryExhaustedAfterThreeAttemptsRethrowsAggregatedTimeline() {
        failFirst = Integer.MAX_VALUE;
        LlmRetryPolicy policy = new LlmRetryPolicy(3, 10, 500);
        LlmProviderFactory factory = LlmTestFixtures.realFactory(MAPPER);

        ServiceException ex = assertThrows(ServiceException.class, () ->
                policy.execute(() -> factory.chatFor(request(), healthyEndpoint("only"),
                        Duration.ofSeconds(10))));

        assertEquals(3, requests.get(), "exactly three attempts, never a fourth (retry bound)");
        String msg = ex.getMessage();
        assertTrue(msg.contains("attempt 1") && msg.contains("attempt 2") && msg.contains("attempt 3"),
                "aggregated error must carry the three-attempt timeline: " + msg);
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, ex.getCode(), "original error code semantics preserved");
    }

    @Test
    void secondAttemptSuccessReturnsImmediatelyWithoutThirdRequest() {
        failFirst = 1;
        LlmRetryPolicy policy = new LlmRetryPolicy(3, 10, 500);
        LlmProviderFactory factory = LlmTestFixtures.realFactory(MAPPER);

        LlmChatResult result = policy.execute(() ->
                factory.chatFor(request(), healthyEndpoint("only"), Duration.ofSeconds(10)));

        assertEquals("fallback ok", result.content());
        assertEquals(2, requests.get(), "success returns immediately; the third attempt never fires");
    }


    @Test
    void emptyProviderChainFailsClosedWithoutAnyHttpRequest() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of();
        LlmProperties p = LlmTestFixtures.realProps();
        p.setBaseUrl("");
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(3, 10, 500));

        ServiceException ex = assertThrows(ServiceException.class, () ->
                chain.chat(request(), 1L, null));
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, ex.getCode(), "50201 fail-closed");
        assertTrue(ex.getMessage().contains("No usable LLM provider configured"),
                "actionable error text: " + ex.getMessage());
        assertEquals(0, requests.get(), "never issue a request with a blank base url (no silent in-memory default)");
    }


    @Test
    void primaryFailureFallsBackToStandbyWithAuditAndNotice() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(new LlmConfigBrief(9L, "standby", "standby-prov", "m",
                "sk-test", healthyUrl, "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = deadEndpointProject();
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        LlmChatResult result = chain.chat(request(), 42L,
                new LlmFallbackNotice(7L, 42L, "AI generation task #42"));

        assertEquals("fallback ok", result.content(), "provider switch succeeds after retries are exhausted");
        assertEquals(1, gw.audits.size(), "the fallback event lands in the audit trail");
        LlmAuditRequest audit = gw.audits.get(0);
        assertEquals("LLM_FALLBACK", audit.action());
        assertEquals(7L, audit.operatorId());
        assertEquals(42L, audit.projectId());
        String snapshot = String.valueOf(audit.before()) + String.valueOf(audit.after());
        assertTrue(snapshot.contains("dead-provider"), "audit names the failing source provider");
        assertTrue(snapshot.contains("standby-prov"), "audit names the effective provider");
        assertTrue(!snapshot.contains("sk-test"), "audit snapshot must never carry credential plaintext: " + snapshot);
        assertEquals(1, gw.notifications.size(), "in-app notice states the fallback reason");
        assertTrue(gw.notifications.get(0).startsWith("AI_LLM_FALLBACK"));
        assertTrue(gw.notifications.get(0).contains("switched to"),
                "notice text: " + gw.notifications.get(0));
    }

    private static LlmConfigBrief deadEndpointProject() {
        return new LlmConfigBrief(1L, "primary", "dead-provider", "m", "sk-x",
                "http://127.0.0.1:1/v1", "project");
    }

    // ── L4 attribution: the exhausted-chain failure text must keep every
    // provider's own reason.
    // L4 evidence 2026-11-06: chain = dead project endpoint then a rate-limiting
    // fallback. Only the LAST provider text was rethrown, so the dead-port I/O
    // signal vanished from the listener exception the dead-letter capture flattens
    // — the ledger classifier never saw a transport token and booked UNKNOWN forever.

    @Test
    void exhaustedChainFailureTextKeepsFirstRefusalSignalOverLast() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(new LlmConfigBrief(9L, "standby", "standby-prov", "m",
                "sk-x", "http://127.0.0.1:2/v1", "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = deadEndpointProject();
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        ServiceException ex = assertThrows(ServiceException.class, () ->
                chain.chat(request(), 42L, new LlmFallbackNotice(7L, 42L, "AI extraction task #42")));

        String msg = ex.getMessage();
        assertTrue(msg.contains("I/O error on POST"),
                "aggregated detail must keep the leading dead-endpoint I/O signal (dead-letter classifier input): " + msg);
        assertTrue(msg.contains("dead-provider") && msg.contains("standby-prov"),
                "aggregated detail names every failed provider: " + msg);
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, ex.getCode(), "error code follows the last provider semantics with zero drift");
    }

    @Test
    void singleCandidateFailureKeepsOriginalMessageWithoutAggregationSection() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of();
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = deadEndpointProject();
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        ServiceException ex = assertThrows(ServiceException.class, () ->
                chain.chat(request(), 42L, new LlmFallbackNotice(7L, 42L, "AI extraction task #42")));

        assertTrue(!ex.getMessage().contains("full-chain failure details"),
                "a single candidate rethrows the original message untouched, no second wording set: " + ex.getMessage());
        assertEquals(BizErrorCode.AI_PROVIDER_ERROR, ex.getCode());
    }


    @Test
    void fallbackCandidateRebuildKeepsToolsAndToolChoice() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(new LlmConfigBrief(9L, "standby", "standby-prov", "m",
                "sk-test", healthyUrl, "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = deadEndpointProject();
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        ChatCompletionRequest fcRequest = new ChatCompletionRequest("m",
                List.of(new ChatMessage("user", "look up login cases")), null, null,
                List.of(new ChatToolDef(new ChatToolFunction("kb_search", "search", null))),
                "auto");
        LlmChatResult result = chain.chat(fcRequest, 42L, null);

        assertEquals("fallback ok", result.content());
        assertTrue(lastRequestBody != null && lastRequestBody.contains("\"tools\""),
                "fallback candidate request body must keep tools: " + lastRequestBody);
        assertTrue(lastRequestBody.contains("\"tool_choice\":\"auto\""),
                "fallback candidate request body must keep tool_choice: " + lastRequestBody);
    }

    @Test
    // Structured-decoding block (response_format) must survive the fallback
    // candidate rebuild exactly like the FC fields do: the legacy six-arg copy
    // cleared it once and the schema never reached the endpoint (live window
    // w14 proved it, same family as the ReActRunner per-turn rebuild).
    void fallbackCandidateRequestKeepsStructuredResponseFormatOnTheWire() {
        // Same fault injection as the FC passthrough case: dead primary, healthy standby.
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(new LlmConfigBrief(9L, "standby", "standby-prov", "m",
                "sk-test", healthyUrl, "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = deadEndpointProject();
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        ChatCompletionRequest structured = request().withResponseFormat(
                ChatResponseFormat.jsonSchema("case_batch", true,
                        MAPPER.createObjectNode().put("type", "object")));
        LlmChatResult result = chain.chat(structured, 42L, null);

        assertEquals("fallback ok", result.content());
        assertNotNull(lastRequestBody, "standby endpoint should have received a request body");
        assertTrue(lastRequestBody.contains("\"response_format\""),
                "fallback candidate request body must keep response_format: " + lastRequestBody);
        assertTrue(lastRequestBody.contains("\"json_schema\"")
                        && lastRequestBody.contains("\"case_batch\""),
                "response_format block must carry the full schema contract: " + lastRequestBody);
    }


    @Test
    void pinnedModelSurvivesFallbackEndpointRebuild() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(new LlmConfigBrief(9L, "standby", "standby-prov", "standby-model",
                "sk-test", healthyUrl, "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = new LlmConfigBrief(1L, "primary", "dead-provider", "primary-model",
                "sk-x", "http://127.0.0.1:1/v1", "project");
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        ChatCompletionRequest pinned = new ChatCompletionRequest("user-pinned-model",
                List.of(new ChatMessage("user", "hi")), null, null);
        chain.chat(pinned, 42L, null, true);

        assertEquals("user-pinned-model", lastRequestModel,
                "the fallback candidate request must keep the user-pinned model (a stale primary name against a heterogeneous standby endpoint would fail)");
    }

    @Test
    void routedDefaultModelSwitchesToStandbyOwnModelOnFallback() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(new LlmConfigBrief(9L, "standby", "standby-prov", "standby-model",
                "sk-test", healthyUrl, "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = new LlmConfigBrief(1L, "primary", "dead-provider", "primary-model",
                "sk-x", "http://127.0.0.1:1/v1", "project");
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        ChatCompletionRequest routed = new ChatCompletionRequest("primary-model",
                List.of(new ChatMessage("user", "hi")), null, null);
        LlmChatResult result = chain.chat(routed, 42L, null);

        assertEquals("fallback ok", result.content());
        assertEquals("standby-model", lastRequestModel,
                "the default route swaps to the standby endpoint's own model on fallback (existing wiring semantics unchanged)");
    }

    @Test
    void exhaustedChainErrorStaysActionableAndBounded() {
        failFirst = Integer.MAX_VALUE;
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(new LlmConfigBrief(9L, "b2", "prov-b", "m", "sk-test", healthyUrl, "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = new LlmConfigBrief(1L, "b1", "prov-a", "m", "sk-test", healthyUrl, "project");
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        ServiceException ex = assertThrows(ServiceException.class, () ->
                chain.chat(request(), 42L, null));
        assertEquals(2, requests.get(), "retry bound holds; failure aggregates and throws: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("供应商"), // no-cjk-keep: provider-naming token inside the product error sentence
                "error text must stay actionable: " + ex.getMessage());
    }


    @Test
    void chatHandleReportsActiveStandbyEndpointAfterFallback() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(new LlmConfigBrief(9L, "standby", "standby-prov", "standby-model",
                "sk-test", healthyUrl, "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = new LlmConfigBrief(1L, "primary", "dead-provider", "primary-model",
                "sk-x", "http://127.0.0.1:1/v1", "project");
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        LlmChatHandle handle = chain.chatHandle(request(), 42L,
                new LlmFallbackNotice(7L, 42L, "AI generation task #42"));

        assertEquals("standby-prov", handle.activeEndpoint().provider(),
                "the active endpoint is the standby provider after fallback");
        assertEquals("standby-model", handle.activeEndpoint().modelName(),
                "modelName reflects the actually active endpoint (markModel stays truthful)");
        assertEquals("standby-model", lastRequestModel,
                "the fallback candidate request must use the standby model (the primary name would fail on a heterogeneous provider)");
        assertEquals("fallback ok", handle.result().content());
    }

    @Test
    void chatHandleReportsPrimaryEndpointWhenHealthy() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of();
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = new LlmConfigBrief(1L, "primary", "primary-prov", "primary-model",
                "sk-test", healthyUrl, "project");
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(LlmTestFixtures.realFactory(MAPPER), router, gw,
                new LlmRetryPolicy(2, 10, 500));

        LlmChatHandle handle = chain.chatHandle(request(), 42L, null);

        assertEquals("primary-prov", handle.activeEndpoint().provider(),
                "without fallback the active endpoint is the primary route");
        assertEquals(0, gw.audits.size(), "the success path adds zero audit overhead");
    }


    @Test
    void routeChainOrdersPrimaryDeduplicatesAndDropsBlankUrls() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        gw.briefs = List.of(
                new LlmConfigBrief(1L, "same-as-primary", "p1", "m", "k", healthyUrl, "default"),
                new LlmConfigBrief(2L, "other", "p2", "m2", "k2", "http://127.0.0.1:2/v1", "default"),
                new LlmConfigBrief(3L, "blank-url", "p3", "m3", "k3", "", "default"));
        LlmProperties p = LlmTestFixtures.realProps();
        gw.projectBrief = new LlmConfigBrief(5L, "primary", "primary-prov", "m", "k",
                healthyUrl, "project");
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);

        List<LlmEndpointConfig> chain = router.routeChain(1L);
        assertEquals(2, chain.size(), "primary plus one deduplicated entry (same base url merged, blank urls dropped)");
        assertEquals("primary-prov", chain.get(0).provider(), "the primary route ranks first");
        assertEquals("p2", chain.get(1).provider());
    }


    @Test
    void hotUpdateTimeoutConfigAppliesAndInvalidValuesFallBack() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        LlmProperties p = new LlmProperties();
        p.setTimeoutSeconds(45);
        LlmTimeoutResolver resolver = new LlmTimeoutResolver(gw, p);

        gw.timeoutConfigValue = "10";
        assertEquals(Duration.ofSeconds(10), resolver.resolve(), "the config-center value takes effect without a restart");
        gw.timeoutConfigValue = "60";
        assertEquals(Duration.ofSeconds(60), resolver.resolve(), "a changed value applies on the next call (hot update)");
        gw.timeoutConfigValue = "abc";
        assertEquals(Duration.ofSeconds(45), resolver.resolve(), "an invalid value falls back to the config file value without breaking the chain");
        gw.timeoutConfigValue = null;
        assertEquals(Duration.ofSeconds(45), resolver.resolve(), "a missing config key falls back to the config file value");
    }

    @Test
    void mockProviderBypassesWholeChainWithoutHttp() {
        GatewayRecordingStub gw = new GatewayRecordingStub();
        LlmProperties p = new LlmProperties();
        LlmProviderFactory mockFactory = new LlmProviderFactory(new MockLlmProvider("mm"), p, MAPPER);
        ProjectLlmRouter router = new ProjectLlmRouter(gw, p);
        LlmFallbackChain chain = new LlmFallbackChain(mockFactory, router, gw,
                new LlmRetryPolicy(3, 10, 500));

        LlmChatResult result = chain.chat(request(), 1L, null);
        assertTrue(result.content().startsWith("[mock-generated]"),
                "the local development stand-in passes straight through");
        assertEquals(0, requests.get());
    }
}
