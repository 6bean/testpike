package com.sixbean.testpike.admin.llmconfig.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.llmconfig.api.dto.LlmProbeDraftRequest;
import com.sixbean.testpike.admin.llmconfig.api.dto.LlmProbeReceiptView;
import com.sixbean.testpike.admin.llmconfig.infrastructure.remote.client.StubLlmConfigClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Admin bridge contract test for the draft-config trial run.
 * Same rule family as GoldenPackBridgeTest:
 * (1) every draft field reaches the core client untouched — a dropped configId
 * silently disables the stored-key backfill, a dropped modelType probes the
 * wrong face;
 * (2) the core receipt passes back exactly — a dropped errorType loses the
 * localized repair sentence, a dropped timing empties the stage row;
 * (3) JSON field names mirror the core internal contract one-to-one, because
 * the cross-service bridge matches by name (the token set is also pinned:
 * core and the frontend repair-key map are written against it).
 * StubLlmConfigClient is the stand-in here; the real admin-to-core hop is
 * covered by the L3/E2E legs at segment close.
 */
class LlmProbeBridgeTest {

    private final StubLlmConfigClient client = new StubLlmConfigClient();
    private final LlmConfigController controller = new LlmConfigController(client, null);
    private final ObjectMapper mapper = new ObjectMapper();

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void loginAdmin() {
        UserContext.set(new CurrentUser(1L, "admin", "A", "Admin", List.of("ADMIN"),
                System.currentTimeMillis() + 3600_000, null));
    }

    @Test
    void probeForwardsTheWholeDraftAndReturnsTheCoreReceiptUntouched() {
        loginAdmin();
        LlmProbeReceiptView receipt = new LlmProbeReceiptView(true, null, null,
                120L, 850L, 2400L, "hello from the model", 7, 5);
        client.returnedProbeReceipt(receipt);
        LlmProbeDraftRequest draft = new LlmProbeDraftRequest(42L, "deepseek", "deepseek-chat",
                "sk-draft-key", "https://api.deepseek.com/v1", 2, 1536);

        LlmProbeReceiptView answer = controller.probe(draft).getData();

        assertSame(receipt, answer,
                "the receipt must pass through untouched — timings and usage belong to core");
        LlmProbeDraftRequest sent = client.lastProbeDraft();
        assertEquals(42L, sent.configId(),
                "a dropped configId silently kills the stored-key backfill for blank drafts");
        assertEquals("deepseek", sent.provider());
        assertEquals("deepseek-chat", sent.modelName());
        assertEquals("sk-draft-key", sent.apiKey(),
                "a dropped draft key probes the stored secret instead of what the user typed");
        assertEquals("https://api.deepseek.com/v1", sent.baseUrl());
        assertEquals(2, sent.modelType(),
                "a dropped modelType probes the generation face when an embedding row was meant");
        assertEquals(1536, sent.embeddingDimension(),
                "a dropped width probes the provider default instead of the declared shape");
    }

    @Test
    void jsonFieldNamesMirrorTheCoreContract() throws Exception {
        JsonNode draftJson = mapper.valueToTree(
                new LlmProbeDraftRequest(null, "openai", "gpt", null, "https://x/v1", 2, null));
        assertEquals(List.of("configId", "provider", "modelName", "apiKey", "baseUrl", "modelType",
                        "embeddingDimension"),
                namesOf(draftJson),
                "the admin request shape must byte-match the core internal probe contract");

        JsonNode receiptJson = mapper.valueToTree(new LlmProbeReceiptView(
                false, "auth_failed", "HTTP 401", null, null, 30L, null, 0, 0));
        assertEquals(List.of("ok", "errorType", "errorDetail", "headersMs", "firstByteMs",
                        "completeMs", "sample", "promptTokens", "completionTokens"),
                namesOf(receiptJson),
                "the admin view shape must byte-match the core receipt the frontend maps onto");
        assertEquals("auth_failed", receiptJson.get("errorType").asText());
        assertFalse(receiptJson.get("ok").asBoolean());
        assertTrue(receiptJson.get("completeMs").asLong() == 30L);
    }

    @Test
    void failureReceiptKeepsErrorTypeForTheLocalizedRepairSentence() {
        loginAdmin();
        LlmProbeReceiptView refused = new LlmProbeReceiptView(false, "connect_refused",
                "Connection refused: api.internal:9999", null, null, 15L, null, 0, 0);
        client.returnedProbeReceipt(refused);

        LlmProbeReceiptView answer = controller.probe(new LlmProbeDraftRequest(
                null, "custom", "m", "k", "http://api.internal:9999/v1", 1, null)).getData();

        assertEquals("connect_refused", answer.errorType(),
                "a lost errorType falls the dialog back to the generic repair sentence");
        assertEquals("Connection refused: api.internal:9999", answer.errorDetail(),
                "the provider-side detail is the only clue naming where the refusal came from");
    }

    private static List<String> namesOf(JsonNode node) {
        List<String> names = new java.util.ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
