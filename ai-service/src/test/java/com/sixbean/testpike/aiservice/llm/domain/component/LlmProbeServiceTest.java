package com.sixbean.testpike.aiservice.llm.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmProbeRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmProbeResult;
import com.sixbean.testpike.aiservice.llm.infrastructure.client.LlmProbeFailureException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ServerSocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Model-config "test" button probe face (ai-service leg).
 * Runs the real HTTP client stack against a local programmable stub plus a
 * closed port; zero DB. Contract under test: draft config in, typed verdict
 * out (stage timings + sample on success, error token + fix hint on failure),
 * the API key never surfaces in the serialized result.
 */
class LlmProbeServiceTest {

    private static final String SECRET = "sk-PROBESECRET-9f3a";

    private static final String SSE_OK = """
            data: {"choices":[{"index":0,"delta":{"content":"pong"}}],"model":"probe-model"}

            data: {"choices":[],"usage":{"prompt_tokens":3,"completion_tokens":2}}

            data: [DONE]

            """;

    private final LlmProbeService service = new LlmProbeService(new ObjectMapper());

    @Test
    void chatProbeAgainstLiveStubReportsOkWithStageTimingsAndSample() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(200, SSE_OK);
            LlmProbeResult result = service.probe(chatDraft(stub.baseUrl(), 30));
            assertTrue(result.ok(), "live stub chat probe must be ok: " + result.errorDetail());
            assertNull(result.errorType());
            assertTrue(result.sample().contains("pong"), "sample must carry the model reply");
            assertEquals(3, result.promptTokens());
            assertEquals(2, result.completionTokens());
            assertNotNull(result.headersMs());
            assertNotNull(result.firstByteMs());
            assertNotNull(result.completeMs());
            assertTrue(result.firstByteMs() >= result.headersMs(),
                    "first byte can never precede the response headers");
            assertTrue(result.completeMs() >= result.firstByteMs(),
                    "completion can never precede the first byte");
        }
    }

    @Test
    void wrongKeyIsClassifiedAuthFailedWithProviderHintAndNoKeyLeak() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(401, "{\"error\":{\"message\":\"Incorrect API key provided\","
                    + "\"type\":\"invalid_request_error\"}}");
            LlmProbeResult result = service.probe(chatDraft(stub.baseUrl(), 30));
            assertFalse(result.ok());
            assertEquals(LlmProbeFailureException.AUTH_FAILED, result.errorType());
            assertTrue(result.errorDetail().contains("Incorrect API key"),
                    "provider hint must reach the caller verbatim");
            assertKeyNeverSerialized(result);
        }
    }

    @Test
    void unknownModelIsClassifiedModelNotFound() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(404, "{\"error\":{\"message\":\"The model 'ghost' does not exist\"}}");
            LlmProbeResult result = service.probe(chatDraft(stub.baseUrl(), 30));
            assertFalse(result.ok());
            assertEquals(LlmProbeFailureException.MODEL_NOT_FOUND, result.errorType());
            assertKeyNeverSerialized(result);
        }
    }

    @Test
    void throttledUpstreamIsClassifiedRateLimited() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(429, "{\"error\":{\"message\":\"Too many requests\"}}");
            LlmProbeResult result = service.probe(chatDraft(stub.baseUrl(), 30));
            assertFalse(result.ok());
            assertEquals(LlmProbeFailureException.RATE_LIMITED, result.errorType());
        }
    }

    @Test
    void otherHttpFailuresFallIntoProviderErrorWithStatusKept() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(500, "{\"error\":{\"message\":\"upstream exploded\"}}");
            LlmProbeResult result = service.probe(chatDraft(stub.baseUrl(), 30));
            assertFalse(result.ok());
            assertEquals(LlmProbeFailureException.PROVIDER_ERROR, result.errorType());
            assertTrue(result.errorDetail().contains("500"),
                    "status code must stay visible for the fix hint");
        }
    }

    @Test
    void closedPortIsClassifiedConnectRefusedNotRawException() throws IOException {
        int deadPort = freeClosedPort();
        LlmProbeResult result = service.probe(chatDraft(
                "http://127.0.0.1:" + deadPort + "/v1", 10));
        assertFalse(result.ok());
        assertEquals(LlmProbeFailureException.CONNECT_REFUSED, result.errorType());
        assertKeyNeverSerialized(result);
    }

    @Test
    void slowHeadersBeyondProbeBudgetIsClassifiedTimeout() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondAfter(200, SSE_OK, 2500);
            LlmProbeResult result = service.probe(chatDraft(stub.baseUrl(), 1));
            assertFalse(result.ok());
            assertEquals(LlmProbeFailureException.TIMEOUT, result.errorType());
        }
    }

    @Test
    void blankDraftFieldsAreRefusedHonestlyWithoutTouchingTheNetwork() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(200, SSE_OK);
            LlmProbeResult noUrl = service.probe(
                    new LlmProbeRequest("", SECRET, "m", "openai", "chat", 30));
            assertFalse(noUrl.ok());
            assertEquals(LlmProbeFailureException.INVALID_CONFIG, noUrl.errorType());

            LlmProbeResult noKey = service.probe(
                    new LlmProbeRequest(stub.baseUrl(), "", "m", "openai", "chat", 30));
            assertFalse(noKey.ok());
            assertEquals(LlmProbeFailureException.INVALID_CONFIG, noKey.errorType());

            LlmProbeResult noModel = service.probe(
                    new LlmProbeRequest(stub.baseUrl(), SECRET, "", "openai", "chat", 30));
            assertFalse(noModel.ok());
            assertEquals(LlmProbeFailureException.INVALID_CONFIG, noModel.errorType());
            assertEquals(0, stub.requestCount(),
                    "a refused draft must not burn a paid provider call");
        }
    }

    @Test
    void embeddingDraftProbesTheEmbeddingsFaceAndReportsVectorShape() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(200, "{\"data\":[{\"index\":0,\"embedding\":[0.1,0.2,0.3]},"
                    + "{\"index\":1,\"embedding\":[0.4,0.5,0.6]}],"
                    + "\"model\":\"emb-model\",\"usage\":{\"total_tokens\":5}}");
            LlmProbeRequest draft = new LlmProbeRequest(stub.baseUrl(), SECRET,
                    "emb-model", "openai", "embedding", 30);
            LlmProbeResult result = service.probe(draft);
            assertTrue(result.ok(), "embedding probe must be ok: " + result.errorDetail());
            assertTrue(result.sample().contains("dim=3"),
                    "sample must state the vector shape: " + result.sample());
            assertEquals(5, result.promptTokens());
            assertNull(result.firstByteMs(),
                    "the embeddings face has no first-delta stage to report");
            assertKeyNeverSerialized(result);
        }
    }

    /** Declared width rides the wire: the trial must send the production shape
     *  ({@code dimensions}) and a provider that answers the declared width passes. */
    @Test
    void embeddingDraftSendsDeclaredDimensionsAndPassesOnMatchingWidth() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(200, "{\"data\":[{\"index\":0,\"embedding\":[0.1,0.2,0.3]}],"
                    + "\"model\":\"emb-model\",\"usage\":{\"total_tokens\":2}}");
            LlmProbeResult result = service.probe(new LlmProbeRequest(stub.baseUrl(), SECRET,
                    "emb-model", "openai", "embedding", 30, 3));
            assertTrue(result.ok(), "matching width must pass: " + result.errorDetail());
            assertTrue(stub.lastRequestBody().contains("\"dimensions\":3"),
                    "declared width must ride the request body, got: " + stub.lastRequestBody());
            assertKeyNeverSerialized(result);
        }
    }

    /** A provider answering a foreign width would poison ingest: the trial fails
     *  as dim_mismatch and names both numbers (never a silent green). */
    @Test
    void embeddingDraftForeignWidthIsTypedDimMismatchNamingBothNumbers() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(200, "{\"data\":[{\"index\":0,\"embedding\":[0.1,0.2,0.3]}],"
                    + "\"model\":\"emb-model\",\"usage\":{\"total_tokens\":2}}");
            LlmProbeResult result = service.probe(new LlmProbeRequest(stub.baseUrl(), SECRET,
                    "emb-model", "openai", "embedding", 30, 1536));
            assertFalse(result.ok());
            assertEquals(LlmProbeFailureException.DIM_MISMATCH, result.errorType());
            assertTrue(result.errorDetail().contains("1536") && result.errorDetail().contains("3"),
                    "both widths must be named for the repair sentence, got: " + result.errorDetail());
            assertKeyNeverSerialized(result);
        }
    }

    /** Bidirectional branch cover: no declared width keeps the old wire — no
     *  {@code dimensions} key invented, provider default shape reported honestly. */
    @Test
    void embeddingDraftWithoutDeclaredWidthOmitsTheDimensionsKey() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(200, "{\"data\":[{\"index\":0,\"embedding\":[0.1,0.2,0.3]}],"
                    + "\"model\":\"emb-model\",\"usage\":{\"total_tokens\":2}}");
            LlmProbeResult result = service.probe(new LlmProbeRequest(stub.baseUrl(), SECRET,
                    "emb-model", "openai", "embedding", 30, null));
            assertTrue(result.ok(), "undimensioned draft keeps the compatibility face");
            assertFalse(stub.lastRequestBody().contains("dimensions"),
                    "an absent width must not appear in the body, got: " + stub.lastRequestBody());
            assertTrue(result.sample().contains("dim=3"), "shape is still reported");
        }
    }

    @Test
    void embeddingAuthFailureKeepsTheSameClassificationHome() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(401, "{\"error\":{\"message\":\"Incorrect API key provided\"}}");
            LlmProbeResult result = service.probe(new LlmProbeRequest(stub.baseUrl(), SECRET,
                    "emb-model", "openai", "embedding", 30));
            assertFalse(result.ok());
            assertEquals(LlmProbeFailureException.AUTH_FAILED, result.errorType());
        }
    }

    /**
     * The vision draft rides the chat face with an inline image: the
     * serialized request must carry a multimodal content-part set (text plus a
     * base64 data URL image) so the trial genuinely exercises the provider's
     * vision path on the standard compatible endpoint.
     *
     * <p>The image must also be big enough to be accepted: providers enforce a
     * minimum side (10px observed) and answer HTTP 400 for anything smaller, so
     * a 1px probe reported a working model as broken.
     */
    @Test
    void visionDraftProbesChatFaceWithInlineImageParts() throws IOException {
        try (LlmProbeStubServer stub = new LlmProbeStubServer()) {
            stub.respondWith(200, SSE_OK);
            LlmProbeResult result = service.probe(new LlmProbeRequest(stub.baseUrl(), SECRET,
                    "vision-model", "openai", "vision", 30));
            assertTrue(result.ok(), "vision draft must ride the chat face: " + result.errorDetail());
            String sent = stub.lastRequestBody();
            assertNotNull(sent, "the stub must capture the served request body");
            assertTrue(sent.contains("\"image_url\""),
                    "vision draft must carry an inline image part, got: " + sent);
            assertTrue(sent.contains("data:image/png;base64,"),
                    "the probe image must be an inline data URL, got: " + sent);
            assertProbeImageClearsProviderSizeFloor();
            assertKeyNeverSerialized(result);
        }
    }

    /** PNG header check: the probe image must clear the 10px provider floor. */
    private void assertProbeImageClearsProviderSizeFloor() {
        String dataUrl = com.sixbean.testpike.aiservice.llm.domain.component
                .LlmProbeService.PROBE_IMAGE_DATA_URL;
        byte[] png = java.util.Base64.getDecoder().decode(dataUrl.substring(dataUrl.indexOf(',') + 1));
        assertTrue(png.length > 24, "probe image must be a real PNG, got " + png.length + " bytes");
        int width = ((png[16] & 0xff) << 24) | ((png[17] & 0xff) << 16)
                | ((png[18] & 0xff) << 8) | (png[19] & 0xff);
        int height = ((png[20] & 0xff) << 24) | ((png[21] & 0xff) << 16)
                | ((png[22] & 0xff) << 8) | (png[23] & 0xff);
        assertTrue(width > 10 && height > 10,
                "probe image must clear the provider minimum side, got " + width + "x" + height);
    }

    /** The verdict is a paid-trial receipt: the key must never ride back. */
    private void assertKeyNeverSerialized(LlmProbeResult result) throws IOException {
        String serialized = new ObjectMapper().writeValueAsString(result);
        assertFalse(serialized.contains(SECRET),
                "API key leaked into the serialized probe result");
        assertFalse(serialized.contains("Bearer"),
                "Authorization material leaked into the serialized probe result");
    }

    private static LlmProbeRequest chatDraft(String baseUrl, int timeoutSeconds) {
        return new LlmProbeRequest(baseUrl, SECRET, "probe-model", "openai", "chat",
                timeoutSeconds);
    }

    /** Bind-then-release trick for a port nothing can be listening on. */
    private static int freeClosedPort() throws IOException {
        try (ServerSocket probe = new ServerSocket(0)) {
            return probe.getLocalPort();
        }
    }
}
