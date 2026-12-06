package com.sixbean.testpike.core.llmconfig.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.config.domain.component.ConfigCipher;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Factory seed test for the default embedding row of tp_llm_config (baseline
 * ruling 2026-10-28 R37: the dev database must always carry the factory data,
 * so a permanent config row that was historically hand-registered via the
 * admin API gets re-created by a startup seeder instead of manual SQL).
 *
 * <p>Covers: idempotent seeding (anchor = active 1536-dim embedding row, not
 * "table empty"), persisted row shape (model_type=2 / dims=1536 / default /
 * active), ciphertext-only storage (DB column never equals the plaintext key;
 * decrypt round-trip proves it is the gateway master key), and the honest
 * skip path when no gateway endpoint is configured.
 *
 * <p>No TRUNCATE anywhere: the factory rows of other batches are shared on
 * this dev database (R37 fixture rule — presence assertions only).
 */
@SpringBootTest(classes = CoreApplication.class)
class LlmConfigEmbeddingSeedInitializerTest {

    @Autowired
    private LlmConfigEmbeddingSeedInitializer initializer;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ConfigCipher configCipher;

    @Autowired
    private com.sixbean.testpike.core.audit.domain.service.AuditLogService auditLogService;

    private int activeEmbeddingRows() {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_llm_config "
                        + "WHERE model_type = 2 AND embedding_dimension = 1536 AND status = 1",
                Integer.class);
        return n == null ? 0 : n;
    }

    @Test
    void seedIfMissing_leavesExistingRowUntouched_andIsIdempotent() {
        int before = activeEmbeddingRows();
        int created = initializer.seedIfMissing();
        int after = activeEmbeddingRows();

        if (before > 0) {
            // Anchor present => second consumer of the same facts: nothing written.
            assertEquals(0, created, "seeder must not duplicate an active 1536 embedding row");
            assertEquals(before, after);
        } else {
            // Factory row missing => re-create exactly one, replay-safe on rerun.
            assertEquals(1, created, "missing factory embedding row must be seeded");
            assertEquals(1, after);
            assertEquals(0, initializer.seedIfMissing(), "rerun on a seeded table is a no-op");
        }
    }

    @Test
    void seededRow_carriesFrozenShape_andCiphertextKey() {
        assertTrue(initializer.seedIfMissing() >= 0);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT provider, model_name, api_key, base_url, status, is_default, model_type,"
                        + " embedding_dimension FROM tp_llm_config "
                        + "WHERE model_type = 2 AND embedding_dimension = 1536 AND status = 1 "
                        + "ORDER BY id LIMIT 1");
        assertFalse(rows.isEmpty(), "active 1536-dim embedding row must exist after seeding");
        Map<String, Object> row = rows.get(0);
        assertEquals("dashscope-compatible", row.get("provider"));
        assertEquals("text-embedding-v4", row.get("model_name"));
        assertEquals(1, ((Number) row.get("is_default")).intValue());

        String stored = (String) row.get("api_key");
        String gatewayKey = System.getenv("LLM_API_KEY");
        if (gatewayKey == null || gatewayKey.isBlank()) {
            // No gateway key configured locally: row may carry no key, but never plaintext noise.
            assertTrue(stored == null || configCipher.isEnabled(),
                    "a non-null key column requires a working cipher channel");
            return;
        }
        assertNotNull(stored, "gateway master key must be stored when configured");
        assertFalse(gatewayKey.equals(stored), "api_key must never be stored in plaintext");
        assertTrue(configCipher.isEnabled(), "cipher channel must be active to read the row back");
        assertEquals(gatewayKey.trim(), configCipher.decrypt(stored),
                "decrypt round-trip must return the LiteLLM master key");
    }

    /**
     * Baseline self-heal channel must survive the "factory row parked with
     * status=0" world: a re-create hits the duplicate-name guard and deadlocks
     * ensure_baseline (milestone-window evidence, seed row id=3570). The seeder
     * has to revive the existing row in place instead. Restore is guaranteed in
     * finally (R37: factory rows are never left parked by a test).
     */
    @Test
    void seedIfMissing_disabledSameNameRow_revivesInPlaceWithoutCreate() {
        assertTrue(initializer.seedIfMissing() >= 0,
                "factory row must exist before the revive scenario is planted");
        Long factoryId = jdbcTemplate.queryForObject(
                "SELECT min(id) FROM tp_llm_config WHERE name = ?",
                Long.class, LlmConfigEmbeddingSeedInitializer.SEED_ROW_NAME);
        assertNotNull(factoryId, "the frozen factory row must be addressable by name");
        List<Long> activeBefore = jdbcTemplate.queryForList(
                "SELECT id FROM tp_llm_config WHERE model_type = 2"
                        + " AND embedding_dimension = 1536 AND status = 1",
                Long.class);
        try {
            // Plant the observed window symptom: no active 1536-dim anchor left.
            jdbcTemplate.update("UPDATE tp_llm_config SET status = 0"
                    + " WHERE model_type = 2 AND embedding_dimension = 1536");
            assertEquals(0, activeEmbeddingRows(), "anchor must be lost for the revive scenario");

            int revived = initializer.seedIfMissing();

            assertEquals(1, revived, "a disabled same-name factory row must be revived, not re-created");
            assertEquals(1, activeEmbeddingRows(), "anchor must be restored after reviving");
            assertEquals(1, jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM tp_llm_config WHERE id = ? AND status = 1",
                            Integer.class, factoryId).intValue(),
                    "revival must flip the existing row back in place (same id)");
            assertEquals(1, jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM tp_llm_config WHERE name = ?",
                            Integer.class, LlmConfigEmbeddingSeedInitializer.SEED_ROW_NAME).intValue(),
                    "revival must never duplicate the factory row");
            assertEquals(1, jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM tp_llm_config WHERE id = ? AND is_default = 1",
                            Integer.class, factoryId).intValue(),
                    "the revived factory row keeps its per-type default semantics");
            assertEquals(0, initializer.seedIfMissing(), "rerun after revival is a no-op");
        } finally {
            for (Long id : activeBefore) {
                jdbcTemplate.update("UPDATE tp_llm_config SET status = 1 WHERE id = ?", id);
            }
        }
    }

    @Test
    void gatewayUnset_skipsHonestly_withoutWriting() {
        int before = activeEmbeddingRows();
        LlmConfigEmbeddingSeedInitializer offline =
                new LlmConfigEmbeddingSeedInitializer(null, jdbcTemplate, auditLogService, " ", "  ");
        assertEquals(0, offline.seedIfMissing(),
                "without a gateway base_url the seeder must skip (no fake row, no crash)");
        assertEquals(before, activeEmbeddingRows(), "skip path writes nothing");
    }
}
