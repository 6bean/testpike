package com.sixbean.testpike.core.llmconfig.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmConfigInput;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmProbeDraftInput;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmProbeReceipt;
import com.sixbean.testpike.core.llmconfig.infrastructure.remote.client.LlmProbeClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 contract for the draft-config trial run (draft-config trial run, core face):
 * the edit-state empty key is filled from the stored ciphertext (decrypt),
 * the unsaved draft without a key is refused with guidance, the probe never
 * persists anything into tp_llm_config, the audit ledger records the probe
 * event, and the per-minute guardrail rejects over-budget operators.
 *
 * <p>Only the core → ai-service leg is stubbed (the {@link RecordingProbeClient}
 * seam stands where no ai-service process is guaranteed in an L2 window); every
 * other party — PostgreSQL, Redis, ConfigCipher, the audit chain — is real.
 */
@SpringBootTest(classes = CoreApplication.class)
@Import(LlmConfigProbeDraftTest.ProbeClientStubConfig.class)
class LlmConfigProbeDraftTest {

    @TestConfiguration
    static class ProbeClientStubConfig {

        @Bean
        @Primary
        RecordingProbeClient recordingProbeClient() {
            return new RecordingProbeClient();
        }
    }

    /** Records the last forwarded call so assertions see the effective key. */
    static class RecordingProbeClient implements LlmProbeClient {
        final AtomicInteger calls = new AtomicInteger();
        volatile String lastBaseUrl;
        volatile String lastApiKey;
        volatile String lastModelName;
        volatile String lastProvider;
        volatile String lastModelType;
        volatile int lastTimeoutSeconds;
        volatile Integer lastEmbeddingDimension;

        @Override
        public LlmProbeReceipt runProbe(String baseUrl, String apiKey, String modelName,
                                        String provider, String modelType, int timeoutSeconds,
                                        Integer embeddingDimension) {
            calls.incrementAndGet();
            lastBaseUrl = baseUrl;
            lastApiKey = apiKey;
            lastModelName = modelName;
            lastProvider = provider;
            lastModelType = modelType;
            lastTimeoutSeconds = timeoutSeconds;
            lastEmbeddingDimension = embeddingDimension;
            return new LlmProbeReceipt(true, null, null, 1L, 2L, 3L, "pong", 4, 5);
        }
    }

    @Autowired
    private LlmConfigService llmConfigService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RecordingProbeClient probeClient;

    private final List<String> createdNames = new java.util.ArrayList<>();

    @BeforeEach
    @AfterEach
    void dropOwnFixtureRows() {
        jdbcTemplate.update("DELETE FROM tp_llm_config WHERE name LIKE 'llm-probe-fix-%'");
        createdNames.clear();
    }

    /** Fresh ids per run: the rate-guard window is per operator, no cross-run residue. */
    private long freshOperatorId() {
        return 900_000_000L + (System.nanoTime() % 100_000_000L);
    }

    private Set<String> configTableFingerprint() {
        Set<String> seen = new LinkedHashSet<>();
        jdbcTemplate.query("SELECT id, updated_at FROM tp_llm_config ORDER BY id",
                rs -> { seen.add(rs.getLong(1) + "@" + rs.getTimestamp(2)); });
        return seen;
    }

    private long createStoredRow(String suffix, String apiKey) {
        String name = "llm-probe-fix-" + suffix;
        createdNames.add(name);
        var info = llmConfigService.create(1L, new LlmConfigInput(
                name, "deepseek", "deepseek-chat", apiKey,
                "https://api.deepseek.com/v1", 1, 0, "llm-probe fixture"));
        return info.id();
    }

    @Test
    void unsavedDraftWithoutKeyIsRefusedWithGuidance() {
        Set<String> before = configTableFingerprint();
        int callsBefore = probeClient.calls.get();
        ServiceException refusal = assertThrows(ServiceException.class, () ->
                llmConfigService.probeDraft(freshOperatorId(), new LlmProbeDraftInput(
                        null, "deepseek", "deepseek-chat", " ",
                        "https://api.deepseek.com/v1", LlmConfigInput.TYPE_GENERATION)));
        assertTrue(refusal.getMessage().contains("API key"),
                "refusal must name the empty input value, got: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("save"),
                "refusal must point at a fix path (R63), got: " + refusal.getMessage());
        assertEquals(callsBefore, probeClient.calls.get(),
                "a refused draft must never reach the provider leg");
        assertEquals(before, configTableFingerprint(), "probe refusals must not persist");
    }

    @Test
    void editDraftWithBlankKeyForwardsDecryptedStoredKeyAndPersistsNothing() {
        long id = createStoredRow("fill", "sk-real-looking-secret-001");
        Set<String> before = configTableFingerprint();
        LlmProbeReceipt receipt = llmConfigService.probeDraft(freshOperatorId(),
                new LlmProbeDraftInput(id, "deepseek", "deepseek-chat", null,
                        "https://api.deepseek.com/v1", LlmConfigInput.TYPE_GENERATION));
        assertNotNull(receipt);
        assertTrue(receipt.ok());
        assertEquals("sk-real-looking-secret-001", probeClient.lastApiKey,
                "the stored ciphertext must be decrypted before forwarding");
        assertEquals("chat", probeClient.lastModelType);
        assertEquals(60, probeClient.lastTimeoutSeconds,
                "factory guardrail llm.probe.timeout-seconds defaults to 60");
        assertEquals(before, configTableFingerprint(),
                "probe must change no tp_llm_config row (zero-write contract)");
        Integer audits = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_audit_log WHERE object_type = 'llm_config' "
                        + "AND action = 'probe' AND object_id = ?",
                Integer.class, String.valueOf(id));
        assertTrue(audits != null && audits >= 1, "the probe event must land in the audit ledger");
    }

    @Test
    void editDraftOnMissingRowIsRefusedWithGuidance() {
        long missing = 999_999_999L;
        int callsBefore = probeClient.calls.get();
        ServiceException refusal = assertThrows(ServiceException.class, () ->
                llmConfigService.probeDraft(freshOperatorId(), new LlmProbeDraftInput(
                        missing, "deepseek", "deepseek-chat", null,
                        "https://api.deepseek.com/v1", null)));
        assertTrue(refusal.getMessage().contains(String.valueOf(missing)),
                "refusal must name the offending id, got: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("list"),
                "refusal must point back at the config list (R63), got: " + refusal.getMessage());
        assertEquals(callsBefore, probeClient.calls.get());
    }

    @Test
    void embeddingDraftMapsModelTypeToken() {
        String name = "llm-probe-fix-emb";
        createdNames.add(name);
        var info = llmConfigService.create(1L, new LlmConfigInput(
                name, "openai", "text-embedding-3-large", "sk-emb-002",
                "https://api.openai.com/v1", 1, 0, "llm-probe embedding fixture",
                null, null, LlmConfigInput.TYPE_EMBEDDING, 1536));
        llmConfigService.probeDraft(freshOperatorId(), new LlmProbeDraftInput(
                null, "openai", "text-embedding-3-large", "sk-emb-002",
                "https://api.openai.com/v1", LlmConfigInput.TYPE_EMBEDDING, 3072));
        assertEquals("embedding", probeClient.lastModelType);
        assertEquals(3072, probeClient.lastEmbeddingDimension,
                "the draft width must ride the probe leg (production wire shape)");
        assertEquals(info.modelType(), LlmConfigInput.TYPE_EMBEDDING);
    }

    @Test
    void dimensionlessDraftForwardsNullWidth() {
        // Bidirectional branch cover: a draft without a declared width keeps the
        // pre-dimension wire (null forwarded, no invented default).
        llmConfigService.probeDraft(freshOperatorId(), new LlmProbeDraftInput(
                null, "openai", "text-embedding-v4", "sk-dim-fix-1",
                "https://api.openai.com/v1", LlmConfigInput.TYPE_EMBEDDING));
        assertNull(probeClient.lastEmbeddingDimension,
                "absent width must stay absent, never default to a frozen number");
    }

    @Test
    void dimensionOutsideRangeIsRefusedBeforeAnyPaidCall() {
        int callsBefore = probeClient.calls.get();
        for (int bad : new int[]{0, -5, 16001}) {
            ServiceException refusal = assertThrows(ServiceException.class, () ->
                    llmConfigService.probeDraft(freshOperatorId(), new LlmProbeDraftInput(
                            null, "openai", "text-embedding-v4", "sk-dim-fix-1",
                            "https://api.openai.com/v1", LlmConfigInput.TYPE_EMBEDDING, bad)));
            assertTrue(refusal.getMessage().contains(String.valueOf(bad)),
                    "refusal must name the offending width, got: " + refusal.getMessage());
        }
        assertEquals(callsBefore, probeClient.calls.get(),
                "an out-of-range width must never burn a paid provider call");
    }

    @Test
    void overBudgetOperatorIsRejectedOnSeventhCallOfTheMinute() {
        long operator = freshOperatorId();
        LlmProbeDraftInput draft = new LlmProbeDraftInput(null, "deepseek", "deepseek-chat",
                "sk-budget-check", "https://api.deepseek.com/v1", LlmConfigInput.TYPE_GENERATION);
        for (int i = 0; i < 6; i++) {
            assertNotNull(llmConfigService.probeDraft(operator, draft));
        }
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> llmConfigService.probeDraft(operator, draft));
        assertTrue(refusal.getMessage().toLowerCase().contains("minute"),
                "rejection must state the per-minute guardrail, got: " + refusal.getMessage());
    }

    /**
     * Visual draft rides the tri-state token map: type 3 forwards "vision" to
     * the probe leg (before the visual enum existed it folded into "chat" and
     * the trial never exercised the multimodal path).
     */
    @Test
    void visualDraftMapsVisionProbeToken() {
        llmConfigService.probeDraft(freshOperatorId(), new LlmProbeDraftInput(
                null, "openai", "gpt-4o-mini", "sk-vis-probe-003",
                "https://api.openai.com/v1", 3));
        assertEquals("vision", probeClient.lastModelType);
    }
}
