package com.sixbean.testpike.core.support;

import com.sixbean.testpike.core.CoreApplication;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the 12-07 report ruling "test sweeps must never delete admin
 * configs" (rulings.yaml R93): the shared L2 sweep is snapshot-scoped, so a
 * hand-registered tp_llm_config row (the deleted doubao-embedding-vision
 * incident) survives every later sweep, and the default flag hands back to
 * whoever held it before the JVM, not necessarily the factory row.
 */
@SpringBootTest(classes = CoreApplication.class)
class LlmConfigSharedDbFixtureTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void adminRowsAndSnapshotDefaultSurviveEverySweep() {
        LlmConfigSharedDbFixture.resetBaselineSnapshotForTests();
        String uniq = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String adminRow = "t93contract-admin-" + uniq;
        String testRow = "t93contract-late-" + uniq;
        try {
            // an admin-registered embedding row that predates the sweep
            jdbcTemplate.update("INSERT INTO tp_llm_config (name, provider, model_name, api_key,"
                            + " base_url, status, is_default, model_type, embedding_dimension,"
                            + " tokenizer_family, created_by) VALUES (?, 'dashscope-compatible',"
                            + " 'contract-admin-model', 'sk-never-called', 'http://admin.test/v1',"
                            + " 0, 0, 2, 1024, 'auto', 1)", adminRow);
            Long adminId = jdbcTemplate.queryForObject(
                    "SELECT id FROM tp_llm_config WHERE name = ?", Long.class, adminRow);
            assertNotNull(adminId);

            LlmConfigSharedDbFixture.cleanPreservingFactory(jdbcTemplate, List.of());
            assertTrue(LlmConfigSharedDbFixture.baselineSnapshotIdsForTests().contains(adminId),
                    "first sweep must capture the admin row into the baseline snapshot");

            // the JVM's own row promoted to default afterwards (what a
            // default-switching test leaves mid-run)
            Long snapshotDefaultId = jdbcTemplate.queryForObject(
                    "SELECT id FROM tp_llm_config WHERE model_type = 2 AND is_default = 1"
                            + " AND status = 1", Long.class);
            jdbcTemplate.update("INSERT INTO tp_llm_config (name, provider, model_name, api_key,"
                            + " base_url, status, is_default, model_type, embedding_dimension,"
                            + " tokenizer_family, created_by) VALUES (?, 'dashscope-compatible',"
                            + " 'contract-late-model', 'sk-never-called', 'http://late.test/v1',"
                            + " 1, 0, 2, 1024, 'auto', 1)", testRow);
            Long lateId = jdbcTemplate.queryForObject(
                    "SELECT id FROM tp_llm_config WHERE name = ?", Long.class, testRow);
            jdbcTemplate.update("UPDATE tp_llm_config SET is_default = 0 WHERE model_type = 2");
            jdbcTemplate.update("UPDATE tp_llm_config SET is_default = 1 WHERE id = ?", lateId);

            // the sweep deletes the late test row and hands the default back
            LlmConfigSharedDbFixture.cleanPreservingFactory(jdbcTemplate, List.of());
            Integer lateAlive = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_llm_config WHERE id = ?", Integer.class, lateId);
            assertEquals(0, lateAlive, "post-snapshot test rows must still be swept");
            Integer adminAlive = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_llm_config WHERE id = ?", Integer.class, adminId);
            assertEquals(1, adminAlive, "admin baseline rows must survive every sweep");
            if (snapshotDefaultId != null) {
                Integer rearmed = jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM tp_llm_config WHERE id = ? AND is_default = 1"
                                + " AND status = 1", Integer.class, snapshotDefaultId);
                assertEquals(1, rearmed, "the snapshot default must be re-armed, not the factory name");
            }
        } finally {
            jdbcTemplate.update("DELETE FROM tp_llm_config WHERE name IN (?, ?)", adminRow, testRow);
            // let every later class capture a clean snapshot
            LlmConfigSharedDbFixture.resetBaselineSnapshotForTests();
            if (jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM tp_llm_config WHERE model_type = 2 AND is_default = 1"
                            + " AND status = 1", Integer.class) == 0) {
                // a cleared-by-test default with no snapshot row (fresh slot DB)
                // falls back to the factory identity re-arm on the next sweep
                LlmConfigSharedDbFixture.cleanPreservingFactory(jdbcTemplate, List.of());
            }
        }
    }
}
