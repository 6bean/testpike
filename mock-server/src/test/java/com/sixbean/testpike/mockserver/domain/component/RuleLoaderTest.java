package com.sixbean.testpike.mockserver.domain.component;

import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Rule loader pull semantics: pin on drift, keep the last good pin across core
 * outages (serve-last-good), surface staleness honestly (fail-closed report),
 * and stay idle when no routing handle is configured.
 * <p>HTTP is the isolated infrastructure seam here; the real chain (admin ->
 * core snapshot -> loader) is proven at L3 in the follow-up verification pack.
 */
class RuleLoaderTest {

    private static final String CORE_URL = "http://core.test";
    private static final String SNAPSHOT_URL =
            CORE_URL + "/internal/mock/snapshot?spaceKey=demo";

    private final MockRestServiceServer server;
    private final RuleLoader loader;

    RuleLoaderTest() {
        RestClient.Builder builder = RestClient.builder().baseUrl(CORE_URL);
        this.server = MockRestServiceServer.bindTo(builder).build();
        this.loader = new RuleLoader(builder.build(), "demo", 30);
    }

    private void respondWithSnapshot(String version) {
        server.expect(requestTo(SNAPSHOT_URL)).andRespond(withSuccess(
                "{\"code\":\"0\",\"msg\":\"ok\",\"data\":{\"version\":\"" + version
                        + "\",\"space\":{\"spaceKey\":\"demo\"}}}", MediaType.APPLICATION_JSON));
    }

    @Test
    void pinsVersionFromFirstSuccessfulSnapshot() {
        respondWithSnapshot("v7");
        loader.refresh();
        assertTrue(loader.everLoaded(), "first pull must hold a pin");
        assertEquals("v7", loader.pinnedVersion());
        assertEquals("demo", loader.pinnedSpaceKey());
        assertFalse(loader.isStale(), "fresh pin is not stale");
        assertEquals(0, loader.consecutiveFailures());
    }

    @Test
    void keepsLastGoodPinAndFlagsStaleWhileCoreUnreachable() {
        respondWithSnapshot("v7");
        loader.refresh();
        server.reset();
        server.expect(requestTo(SNAPSHOT_URL)).andRespond(withServerError());
        loader.refresh();
        assertEquals("v7", loader.pinnedVersion(), "outage must not drop the last good pin");
        assertEquals(1, loader.consecutiveFailures());
        assertTrue(loader.isStale(), "unconfirmed pin has to surface as stale");
    }

    @Test
    void rePinsOnlyOnContentDrift() {
        respondWithSnapshot("v7");
        loader.refresh();
        server.reset();
        respondWithSnapshot("v8");
        loader.refresh();
        assertEquals("v8", loader.pinnedVersion());
        assertFalse(loader.isStale());
    }

    @Test
    void activeRecordingIdTracksThePinnedSnapshotContent() {
        server.reset();
        server.expect(requestTo(SNAPSHOT_URL)).andRespond(withSuccess(
                "{\"code\":\"0\",\"data\":{\"version\":\"v9\",\"space\":{\"spaceKey\":\"demo\"},"
                        + "\"activeRecordingId\":42}}", MediaType.APPLICATION_JSON));
        loader.refresh();
        assertEquals(42L, loader.activeRecordingId(),
                "the forwarder slot reads the open cassette box id off the pinned snapshot");
        server.reset();
        server.expect(requestTo(SNAPSHOT_URL)).andRespond(withSuccess(
                "{\"code\":\"0\",\"data\":{\"version\":\"v10\",\"space\":{\"spaceKey\":\"demo\"}}}",
                MediaType.APPLICATION_JSON));
        loader.refresh();
        assertTrue(loader.activeRecordingId() == null,
                "a re-pinned envelope without the field (sealed box or older core) means open state = null, never a stale id");
    }

    @Test
    void chaosDialTracksThePinnedSnapshotContent() {
        // the dial is traffic content and rides the pin swap —
        // a generation without the field decodes to 0 (tolerant read, older
        // core), an out-of-range value is clamped, never trusted as-is.
        server.reset();
        server.expect(requestTo(SNAPSHOT_URL)).andRespond(withSuccess(
                "{\"code\":\"0\",\"data\":{\"version\":\"v11\",\"space\":{\"spaceKey\":\"demo\","
                        + "\"chaosPercent\":40}}}", MediaType.APPLICATION_JSON));
        loader.refresh();
        assertEquals(40, loader.chaosPercent(), "the fault kernel reads the dial off the pinned snapshot");
        server.reset();
        server.expect(requestTo(SNAPSHOT_URL)).andRespond(withSuccess(
                "{\"code\":\"0\",\"data\":{\"version\":\"v12\",\"space\":{\"spaceKey\":\"demo\"}}}",
                MediaType.APPLICATION_JSON));
        loader.refresh();
        assertEquals(0, loader.chaosPercent(),
                "a re-pinned envelope without the field means no injection, never a stale dial");
        server.reset();
        server.expect(requestTo(SNAPSHOT_URL)).andRespond(withSuccess(
                "{\"code\":\"0\",\"data\":{\"version\":\"v13\",\"space\":{\"spaceKey\":\"demo\","
                        + "\"chaosPercent\":250}}}", MediaType.APPLICATION_JSON));
        loader.refresh();
        assertEquals(100, loader.chaosPercent(),
                "an out-of-range dial is clamped to the honest ceiling before the kernel sees it");
    }

    @Test
    void pollsEveryPublishedSpaceWhenNoHandleIsConfigured() {
        RestClient.Builder builder = RestClient.builder().baseUrl(CORE_URL);
        MockRestServiceServer multiServer = MockRestServiceServer.bindTo(builder).build();
        RuleLoader multi = new RuleLoader(builder.build(), "", 30);
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot/list"))
                .andRespond(withSuccess(
                        "{\"code\":\"0\",\"msg\":\"ok\",\"data\":[\"alpha\",\"beta\"]}",
                        MediaType.APPLICATION_JSON));
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot?spaceKey=alpha"))
                .andRespond(withSuccess(
                        "{\"code\":\"0\",\"data\":{\"version\":\"a1\","
                                + "\"space\":{\"spaceKey\":\"alpha\"}}}",
                        MediaType.APPLICATION_JSON));
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot?spaceKey=beta"))
                .andRespond(withSuccess(
                        "{\"code\":\"0\",\"data\":{\"version\":\"b1\","
                                + "\"space\":{\"spaceKey\":\"beta\",\"id\":77,\"projectId\":9}}}",
                        MediaType.APPLICATION_JSON));
        multi.refresh();
        assertNotNull(multi.pin("alpha"), "every published handle must hold a pin");
        assertEquals("a1", multi.pin("alpha").version());
        assertEquals("b1", multi.pin("beta").version());
        assertEquals(77L, multi.pin("beta").spaceId());
        assertEquals(9L, multi.pin("beta").projectId());
        assertNull(multi.pin("gamma"), "an unpublished handle has no pin");
        assertFalse(multi.isStale("alpha"));
        multiServer.verify();
    }

    @Test
    void dropsThePinOfASpaceThatLeftThePublishedList() {
        RestClient.Builder builder = RestClient.builder().baseUrl(CORE_URL);
        MockRestServiceServer multiServer = MockRestServiceServer.bindTo(builder).build();
        RuleLoader multi = new RuleLoader(builder.build(), "", 30);
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot/list"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":[\"alpha\",\"beta\"]}",
                        MediaType.APPLICATION_JSON));
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot?spaceKey=alpha"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":{\"version\":\"a1\",\"space\":{}}}",
                        MediaType.APPLICATION_JSON));
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot?spaceKey=beta"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":{\"version\":\"b1\",\"space\":{}}}",
                        MediaType.APPLICATION_JSON));
        multi.refresh();
        assertNotNull(multi.pin("beta"));
        multiServer.reset();
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot/list"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":[\"alpha\"]}",
                        MediaType.APPLICATION_JSON));
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot?spaceKey=alpha"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":{\"version\":\"a1\",\"space\":{}}}",
                        MediaType.APPLICATION_JSON));
        multi.refresh();
        assertNull(multi.pin("beta"), "a handle that is no longer published must stop serving");
        assertNotNull(multi.pin("alpha"));
        multiServer.verify();
    }

    @Test
    void staysClosedWhenNoSpaceIsPublished() {
        RestClient.Builder builder = RestClient.builder().baseUrl(CORE_URL);
        MockRestServiceServer multiServer = MockRestServiceServer.bindTo(builder).build();
        RuleLoader multi = new RuleLoader(builder.build(), "", 30);
        multiServer.expect(requestTo(CORE_URL + "/internal/mock/snapshot/list"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":[]}",
                        MediaType.APPLICATION_JSON));
        multi.refresh();
        assertFalse(multi.everLoaded(), "an empty published list means no pull");
        assertTrue(multi.isStale("anything"), "nothing pinned is by definition stale");
        multiServer.verify();
    }
}
