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
 * <p>Covers: idempotent seeding (R93 anchor = any active embedding row, the
 * domain needs a live default rather than a fixed dimension; not "table
 * empty"), persisted row shape (model_type=2 / dims=1536 / factory name /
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
                        + "WHERE model_type = 2 AND status = 1",
                Integer.class);
        return n == null ? 0 : n;
    }

    @Test
    void seedIfMissing_leavesExistingRowUntouched_andIsIdempotent() {
        int before = activeEmbeddingRows();
        int created = initializer.seedIfMissing();
        int after = activeEmbeddingRows();

        if (before > 0) {
            // Anchor present => second consumer of the same facts: nothing written
            // (R93: admin-registered rows satisfy the anchor; the seeder stays away).
            assertEquals(0, created, "seeder must not duplicate while an active embedding row exists");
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
                        + "WHERE name = ? AND model_type = 2 AND status = 1 "
                        + "ORDER BY id LIMIT 1",
                LlmConfigEmbeddingSeedInitializer.SEED_ROW_NAME);
        assertFalse(rows.isEmpty(), "the factory embedding row must exist after seeding");
        Map<String, Object> row = rows.get(0);
        assertEquals("dashscope-compatible", row.get("provider"));
        assertEquals("text-embedding-v4", row.get("model_name"));
        // R93: an admin-promoted default is legitimate; the frozen default claim
        // only applies while the factory row is the sole active embedding row.
        if (activeEmbeddingRows() == 1) {
            assertEquals(1, ((Number) row.get("is_default")).intValue());
        }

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
        List<Map<String, Object>> domainBefore = jdbcTemplate.queryForList(
                "SELECT id, status, is_default FROM tp_llm_config WHERE model_type = 2");
        try {
            // Plant the observed window symptom: the embedding domain lost its
            // live rows entirely (R93 anchor = any active type-2 row).
            jdbcTemplate.update("UPDATE tp_llm_config SET status = 0"
                    + " WHERE model_type = 2");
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
            // R93: the parked-flag invariant wins over the frozen factory shape —
            // if an (even parked) admin row still holds the embedding default flag,
            // the revived factory row stays non-default. Exactly one flag holder
            // across the domain either way (uk_llm_default_emb has no status predicate).
            assertEquals(1, jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM tp_llm_config WHERE model_type = 2 AND is_default = 1",
                            Integer.class).intValue(),
                    "the embedding domain keeps exactly one default flag holder across revival");
            assertEquals(0, initializer.seedIfMissing(), "rerun after revival is a no-op");
        } finally {
            // Restore the pre-test shape exactly: clear the revived default
            // first (the per-type unique index forbids two defaults), then put
            // every row's status and flag back.
            jdbcTemplate.update("UPDATE tp_llm_config SET is_default = 0 WHERE model_type = 2");
            for (Map<String, Object> row : domainBefore) {
                jdbcTemplate.update("UPDATE tp_llm_config SET status = ?, is_default = ? WHERE id = ?",
                        row.get("status"), row.get("is_default"), row.get("id"));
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
