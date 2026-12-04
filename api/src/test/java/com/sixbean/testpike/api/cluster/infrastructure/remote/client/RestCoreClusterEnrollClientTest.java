package com.sixbean.testpike.api.cluster.infrastructure.remote.client;

import com.sixbean.testpike.api.mcp.infrastructure.remote.StubCoreHttpServer;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class RestCoreClusterEnrollClientTest {

    
    private static final String SHA_ABC =
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    private StubCoreHttpServer core;
    private RestCoreClusterEnrollClient client;

    @BeforeEach
    void startCore() throws IOException {
        core = StubCoreHttpServer.start();
        client = new RestCoreClusterEnrollClient(core.baseUrl());
    }

    @AfterEach
    void stopCore() {
        core.close();
    }

    @Test
    void pollLegFoldsPlaintextTokenIntoDigestBeforeForwarding() {
        core.enqueue(StubCoreHttpServer.ok("[]"));
        Map<String, Object> body = new HashMap<>();
        body.put("token", "  abc ");
        body.put("fingerprint", "fp-01");
        body.put("limit", 3);
        client.pollCommand(body);
        var call = core.call(0);
        assertEquals("POST", call.method());
        assertEquals("/internal/cluster/commands/poll", call.path());
        assertTrue(call.body().contains("\"tokenDigest\":\"" + SHA_ABC + "\""),
                "the api layer must fold the plaintext token into the trimmed sha256 digest: " + call.body());
        assertFalse(call.body().contains("abc") && !call.body().contains(SHA_ABC),
                "the plaintext token must never linger in the forwarded body: " + call.body());
        assertFalse(call.body().contains("\"token\":\""), "the plaintext token key must be dropped: " + call.body());
        assertTrue(call.body().contains("fp-01"), "fingerprint forwards untouched: " + call.body());
        assertTrue(call.body().contains("\"limit\":3"), "limit forwards untouched: " + call.body());
    }

    @Test
    void pollLegWithExecutorIdKeepsShapeWithoutDigestKey() {
        core.enqueue(StubCoreHttpServer.ok("[]"));
        Map<String, Object> body = new HashMap<>();
        body.put("executorId", 9);
        body.put("limit", 1);
        client.pollCommand(body);
        var call = core.call(0);
        assertFalse(call.body().contains("tokenDigest"), "a token-less shape must not gain a digest key: " + call.body());
        assertTrue(call.body().contains("\"executorId\":9"), call.body());
    }

    @Test
    void pollLegParsesSuccessEnvelopeList() {
        core.enqueue(StubCoreHttpServer.ok(
                "[{\"id\":12,\"commandType\":\"engine-install\",\"status\":1}]"));
        List<Map<String, Object>> polled = client.pollCommand(
                Map.of("token", "abc", "fingerprint", "fp"));
        assertEquals(1, polled.size());
        assertEquals("engine-install", polled.get(0).get("commandType"));
    }

    @Test
    void progressLegForwardsUrlAndBodyAndToleratesVoidEnvelope() {
        core.enqueue(StubCoreHttpServer.ok("null"));
        client.progressCommand(Map.of("commandId", 12, "claimerId", 3,
                "step", "install-npm", "message", "installing engine"));
        var call = core.call(0);
        assertEquals("POST", call.method());
        assertEquals("/internal/cluster/commands/progress", call.path());
        assertTrue(call.body().contains("install-npm"), call.body());
    }

    @Test
    void resultLegForwardsUrlAndBody() {
        core.enqueue(StubCoreHttpServer.ok("null"));
        client.completeCommand(Map.of("commandId", 12, "claimerId", 3,
                "success", true, "resultDetail", "install finished"));
        var call = core.call(0);
        assertEquals("/internal/cluster/commands/result", call.path());
        assertTrue(call.body().contains("\"success\":true"), call.body());
    }

    @Test
    void progressCommand_foldsPlaintextToken_beforeForwarding() {
        core.enqueue(StubCoreHttpServer.ok("null"));
        client.progressCommand(Map.of("commandId", 12, "claimerId", 3, "step", "ack",
                "token", "sec-tok", "fingerprint", "fp-1"));
        var call = core.call(0);
        assertTrue(call.body().contains("tokenDigest"),
                "progress leg must fold like poll: " + call.body());
        assertFalse(call.body().contains("sec-tok"),
                "plaintext token must never reach the core channel: " + call.body());
        assertFalse(call.body().contains("\"token\":"),
                "plaintext key must be dropped: " + call.body());
        assertTrue(call.body().contains("fp-1"),
                "fingerprint passes through untouched: " + call.body());
    }

    @Test
    void completeCommand_foldsPlaintextToken_beforeForwarding() {
        core.enqueue(StubCoreHttpServer.ok("null"));
        client.completeCommand(Map.of("commandId", 12, "claimerId", 3, "success", true,
                "token", "sec-tok", "fingerprint", "fp-2"));
        var call = core.call(0);
        assertTrue(call.body().contains("tokenDigest"), call.body());
        assertFalse(call.body().contains("sec-tok"),
                "plaintext token must never reach the core channel: " + call.body());
    }

    @Test
    void coreBusinessFailureEnvelopeRaisesServiceExceptionWithOriginalText() {
        core.enqueue(StubCoreHttpServer.fail("40001",
                "Claiming a command requires either an executor id or an enrollment token digest"));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> client.pollCommand(Map.of("limit", 1)));
        assertEquals("Claiming a command requires either an executor id or an enrollment token digest",
                ex.getMessage());
        assertEquals(40001, ex.getCode());
    }

    @Test
    void heartbeatLegAppendsStepKeysOnlyWhenPresent() {
        core.enqueue(StubCoreHttpServer.ok("{\"accepted\":true}"));
        client.heartbeat("tk", "fp", "register", "running", "kickoff registration heartbeat");
        var call = core.call(0);
        assertEquals("POST", call.method());
        assertEquals("/internal/cluster/enroll/heartbeat", call.path());
        assertTrue(call.body().contains("\"step\":\"register\""), call.body());
        assertTrue(call.body().contains("\"stepStatus\":\"running\""), call.body());
        assertTrue(call.body().contains("kickoff registration heartbeat"), call.body());
        assertTrue(call.body().contains("\"token\":\"tk\""), call.body());
    }

    @Test
    void heartbeatLegWithLegacyReporterInjectsNoStepKey() {
        core.enqueue(StubCoreHttpServer.ok("null"));
        client.heartbeat("tk", "fp", null, null, null);
        var call = core.call(0);
        assertFalse(call.body().contains("\"step\""),
                "step=null must not inject the key (core legacy shape stays byte-identical): " + call.body());
        assertFalse(call.body().contains("\"components\""),
                "components=null must not inject the key (old reporters zero drift): " + call.body());
    }

    @Test
    void heartbeatLegAppendsComponentsKeyForwardingRowsUntouched() {
        // pack C (03 §2.8): agent platform-family rows forward as-is
        // (no re-shaping here; validation and ledger gates live in core);
        // an empty list = key omitted = old reporters zero drift.
        core.enqueue(StubCoreHttpServer.ok("{\"accepted\":true}"));
        client.heartbeat("tk", "fp-a", null, null, null,
                List.of(Map.of("family", "core", "currentVersion", "1.0.0")));
        var call = core.call(0);
        assertEquals("/internal/cluster/enroll/heartbeat", call.path());
        assertTrue(call.body().contains("\"components\""), call.body());
        assertTrue(call.body().contains("\"core\""), call.body());
        assertTrue(call.body().contains("1.0.0"), call.body());

        core.enqueue(StubCoreHttpServer.ok("{\"accepted\":true}"));
        client.heartbeat("tk", "fp-a", null, null, null, List.of());
        assertFalse(core.call(1).body().contains("\"components\""),
                "an empty list must not inject the key: " + core.call(1).body());
    }

    @Test
    void engineRecipeLegGetByCodeAndPassesResponseThrough() {
        core.enqueue(StubCoreHttpServer.ok(
                "{\"code\":\"mobilewright\",\"installRecipe\":{\"hosts\":{}}}"));
        Map<String, Object> info = client.engineRecipe("mobilewright");
        var call = core.call(0);
        assertEquals("GET", call.method());
        assertEquals("/internal/appauto/engines/mobilewright", call.path());
        assertEquals("mobilewright", info.get("code"));
    }

    @Test
    void enrollLegStillSendsPlaintextTokenForCoreRedemption() {
        core.enqueue(StubCoreHttpServer.ok("{\"tokenId\":5,\"role\":\"executor\"}"));
        Map<String, Object> result = client.enroll("plain-token", "fp-02");
        assertEquals(5, ((Number) result.get("tokenId")).intValue());
        var call = core.call(0);
        assertEquals("/internal/cluster/enroll", call.path());
        assertTrue(call.body().contains("plain-token"), "the enroll leg keeps the plaintext token: " + call.body());
    }
}
