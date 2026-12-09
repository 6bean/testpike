package com.sixbean.testpike.core.support;

import com.sixbean.testpike.core.llmconfig.domain.component.LlmConfigEmbeddingSeedInitializer;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Shared L2 fixture for the tp_llm_config / tp_project factory rows (R37
 * baseline ruling: tests must never TRUNCATE factory data on the shared dev
 * database; the embedding default row seeded by LlmConfigEmbeddingSeedInitializer
 * and its per-type default flag are the frozen baseline shape).
 *
 * <p>Cleanup semantics (12-07 report ruling, admin rows are baseline too):
 * the first sweep of a JVM snapshots the existing tp_llm_config ids and the
 * per-type default row; later sweeps delete only rows created after that
 * snapshot. Factory rows, install defaults and every admin-registered config
 * therefore survive any test sweep — the old "delete all non-factory rows"
 * blanket sweep silently destroyed hand-registered vector models (the deleted
 * doubao-embedding-vision incident). The default flag is re-armed on the
 * snapshot default, so a test that promoted its own row to default and then
 * vanished hands the default back to whoever held it before the run, not
 * necessarily to the factory row. tp_audit_log is an append-only ledger and
 * is left untouched on purpose.
 *
 * <p>The presence anchor is kept byte-identical to tools/ensure_baseline.py
 * LEDGER and LlmConfigEmbeddingSeedInitializer.PRESENCE_SQL, the identity to
 * the seeder constant (single-sourced, no copy); deadlock-victim retry reuses
 * {@link SharedDbTruncate}.
 */
public final class LlmConfigSharedDbFixture {

    /**
     * Factory anchor: an active embedding row (baseline floor 1, R93 shape —
     * the domain needs a live default, not a specific dimension).
     */
    private static final String FACTORY_ANCHOR =
            "model_type = 2 AND status = 1";

    /**
     * Generation-domain install default prefix, byte-identical to the name
     * built by tools/verification/seed_slot_llm_default.py (the single seeding
     * channel for the default generation row). The row is shared-install
     * baseline data (R37): the D5 catalog gate in tools/doc_extract_gates.py
     * demands one active model_type=1 default, so the sweep must never wipe
     * it and the default flag must be re-armed when a promoted test row goes
     * away with it.
     */
    private static final String GEN_INSTALL_PREFIX = "slot-default-";

    private LlmConfigSharedDbFixture() {
    }

    /** Count of factory-anchor rows currently visible (baseline-aware assertions). */
    public static int factoryRowCount(JdbcTemplate jdbcTemplate) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_llm_config WHERE " + FACTORY_ANCHOR, Integer.class);
        return n == null ? 0 : n;
    }

    /**
     * Baseline floor for counting assertions: embedding-domain rows that were
     * already present when this JVM's snapshot was captured (admin-registered
     * rows included) and are still active. Unlike {@link #factoryRowCount}
     * this ignores rows the running test suite created itself, so
     * "own rows + baseline" assertions stay exact on every dev database
     * regardless of how many models an admin has registered.
     */
    public static int baselineEmbeddingCount(JdbcTemplate jdbcTemplate) {
        return baselineActiveCount(jdbcTemplate, 2);
    }

    /**
     * Baseline floor for one model type: rows captured by this JVM's snapshot
     * that are still active. Single source for the per-domain counting
     * assertions (R40) — {@link #baselineEmbeddingCount} delegates here, and a
     * generation-domain assertion that needs the floor uses
     * {@code baselineActiveCount(jdbcTemplate, 1)} instead of a literal.
     */
    public static int baselineActiveCount(JdbcTemplate jdbcTemplate, int modelType) {
        UserBaseline baseline = captureBaseline(jdbcTemplate);
        if (baseline.ids().isEmpty()) {
            return 0;
        }
        String in = baseline.ids().stream().map(String::valueOf)
                .collect(java.util.stream.Collectors.joining(", "));
        Integer n = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_llm_config WHERE model_type = " + modelType
                        + " AND status = 1 AND id IN (" + in + ")", Integer.class);
        return n == null ? 0 : n;
    }

    /**
     * Park every active generation row (status=0) so a test can construct the
     * "no active generation row" world without deleting baseline data (R37:
     * factory, install and admin rows are never deleted by tests). The set is
     * read live: install defaults, admin-registered models and residue left by
     * an earlier aborted run are all someone's baseline (R93 snapshot rule —
     * a test may not assume the shared database holds only the factory shape,
     * so an exact-count assertion parks the whole domain, not one name
     * pattern). Callers must restore in a finally block via
     * {@link #restoreGenerationDomain} ({@link #withParkedGenerationDomain}
     * does both); per-test cleanup re-arms the default flag after any in-test
     * default switch.
     */
    public static List<Long> parkGenerationDomain(JdbcTemplate jdbcTemplate) {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT id FROM tp_llm_config WHERE model_type = 1 AND status = 1", Long.class);
        if (!ids.isEmpty()) {
            jdbcTemplate.update("UPDATE tp_llm_config SET status = 0 WHERE id IN ("
                    + String.join(", ", ids.stream().map(String::valueOf).toList()) + ")");
        }
        return ids;
    }

    /** Put parked generation rows back active (see {@link #parkGenerationDomain}). */
    public static void restoreGenerationDomain(JdbcTemplate jdbcTemplate, List<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        String in = String.join(", ", ids.stream().map(String::valueOf).toList());
        jdbcTemplate.update("UPDATE tp_llm_config SET status = 1 WHERE id IN (" + in + ")");
    }

    /**
     * Run a test body with the whole generation domain parked, always restoring
     * it afterwards (single-sourced try/finally — never park without a
     * guaranteed restore).
     */
    public static void withParkedGenerationDomain(JdbcTemplate jdbcTemplate, Runnable body) {
        List<Long> parked = parkGenerationDomain(jdbcTemplate);
        try {
            body.run();
        } finally {
            restoreGenerationDomain(jdbcTemplate, parked);
        }
    }

    /**
     * Delete all NON-BASELINE tp_llm_config rows, restore the per-type default
     * that was in force when this JVM first swept (the baseline floor and every
     * admin-registered row included), and delete the given fixture projects
     * (exact codes) plus their membership rows. Safe to call in @BeforeEach
     * and @AfterEach.
     */
    public static void cleanPreservingFactory(JdbcTemplate jdbcTemplate, List<String> projectCodes) {
        String predicate = projectCodes.isEmpty() ? "1 = 0"
                : "code IN (" + String.join(", ",
                        projectCodes.stream().map(c -> "'" + c.replace("'", "''") + "'").toList()) + ")";
        cleanPreservingFactoryImpl(jdbcTemplate, predicate);
    }

    /**
     * Same sweep as {@link #cleanPreservingFactory} but projects are matched
     * by code PREFIX (LIKE marker%). Use this when a test class creates codes
     * as marker + per-run unique suffix (§10c fixture hygiene): the prefix is
     * the class-owned namespace, so the sweep self-heals residue from aborted
     * runs without ever touching another class's rows.
     */
    public static void cleanPreservingFactoryByCodePrefix(JdbcTemplate jdbcTemplate,
                                                          List<String> codePrefixes) {
        String predicate = codePrefixes.stream()
                .map(p -> "code LIKE '" + p.replace("'", "''") + "%'")
                .reduce((a, b) -> a + " OR " + b)
                .orElse("1 = 0");
        cleanPreservingFactoryImpl(jdbcTemplate, predicate);
    }

    private static void cleanPreservingFactoryImpl(JdbcTemplate jdbcTemplate, String projectPredicate) {
        UserBaseline baseline = captureBaseline(jdbcTemplate);
        String factory = LlmConfigEmbeddingSeedInitializer.SEED_ROW_NAME;
        SharedDbTruncate.executeAll(jdbcTemplate,
                // Snapshot rule (12-07 report ruling): a sweep may only delete
                // rows this JVM created after its first sweep. Everything that
                // was already in the table when the JVM started — the factory
                // row, install defaults and every admin-registered config — is
                // user baseline data and must never be swept. The name guards
                // stay as a second belt for rows a seeder re-created mid-run
                // under the frozen factory/install shapes.
                "DELETE FROM tp_llm_config WHERE id NOT IN (" + baseline.idList() + ")"
                        + " AND name <> '" + factory.replace("'", "''")
                        + "' AND NOT (model_type = 1 AND name LIKE '"
                        + GEN_INSTALL_PREFIX + "%')",
                // Re-arm the default that was in force at snapshot time, per
                // domain, and only when the domain lost its default entirely —
                // never let the per-type unique index decide. Restoring the
                // snapshot default (not merely the factory name) keeps an
                // admin-promoted default alive across test default switching.
                baseline.defaultRestoreSql(2),
                baseline.defaultRestoreSql(1),
                "DELETE FROM tp_user_project WHERE project_id IN "
                        + "(SELECT id FROM tp_project WHERE " + projectPredicate + ")",
                "DELETE FROM tp_project WHERE " + projectPredicate);
    }

    /**
     * Admin baseline snapshot: row ids plus the per-type default row captured
     * once per JVM at the first sweep. A missing default at capture time
     * (fresh slot DB) falls back to the legacy factory/install re-arm.
     */
    private record UserBaseline(java.util.Set<Long> ids, Map<Integer, Long> defaults) {

        String idList() {
            return ids.isEmpty() ? "-1"
                    : ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", "));
        }

        String defaultRestoreSql(int modelType) {
            Long snapshotDefault = defaults.get(modelType);
            String identity = modelType == 2
                    ? "name = '" + LlmConfigEmbeddingSeedInitializer.SEED_ROW_NAME.replace("'", "''") + "'"
                    : "name LIKE '" + GEN_INSTALL_PREFIX + "%'";
            String target = snapshotDefault != null ? "id = " + snapshotDefault : identity;
            // The per-type unique index on is_default carries no status
            // predicate: a parked row may still hold the flag, and re-arming a
            // second one must never fire uk_llm_default_* — check the flag
            // across all rows, active or parked.
            return "UPDATE tp_llm_config SET is_default = 1 WHERE " + target
                    + " AND model_type = " + modelType + " AND status = 1 AND is_default = 0 "
                    + "AND NOT EXISTS (SELECT 1 FROM tp_llm_config t2 "
                    + "WHERE t2.model_type = " + modelType + " AND t2.is_default = 1)";
        }
    }

    private static volatile UserBaseline baselineSnapshot;

    private static synchronized UserBaseline captureBaseline(JdbcTemplate jdbcTemplate) {
        UserBaseline current = baselineSnapshot;
        if (current != null) {
            return current;
        }
        java.util.Set<Long> ids = new java.util.HashSet<>();
        jdbcTemplate.query("SELECT id FROM tp_llm_config", rs -> {
            ids.add(rs.getLong(1));
        });
        Map<Integer, Long> defaults = new java.util.HashMap<>();
        jdbcTemplate.query("SELECT model_type, id FROM tp_llm_config WHERE is_default = 1 AND status = 1",
                rs -> {
                    defaults.put(rs.getInt(1), rs.getLong(2));
                });
        current = new UserBaseline(ids, defaults);
        baselineSnapshot = current;
        return current;
    }

    /** Test seam: drop the JVM snapshot so a contract test can prove capture semantics. */
    public static synchronized void resetBaselineSnapshotForTests() {
        baselineSnapshot = null;
    }

    /** Test seam: the ids protected by the current snapshot (empty before first sweep). */
    public static java.util.Set<Long> baselineSnapshotIdsForTests() {
        return baselineSnapshot == null ? java.util.Set.of() : baselineSnapshot.ids();
    }
}
