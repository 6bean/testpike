package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Factory seed contract for the three hot keys that drive the honest-refusal
 * regression round (cadence, round budget, dialog account).
 *
 * <p>Pins three sides the runner depends on: the seed file defines these
 * keys with the factory defaults the runner falls back to, the slot database
 * carries those rows after replay, and a second execution of the seed never
 * overwrites a value an operator tuned (ON CONFLICT DO NOTHING), so
 * re-running the upgrade stays a zero-write no-op. The park switch retired
 * under R87-C completes the picture: the retirement migration deletes its
 * seed row, and a full replay (seed insert followed by the retirement
 * delete) converges back to the retired state, which this class pins against
 * the slot database.
 */
@SpringBootTest(classes = CoreApplication.class)
class HonestRefusalRegressionConfigSeedContractTest {

    private static final String SEED_FILE =
            "db/migration/V744__honest_refusal_regression_config_seed.sql";
    private static final String RETIRE_FILE =
            "db/migration/V912__retire_chat_honest_regression_key.sql";
    private static final String KEY_PREFIX = "ai.chat.honest-regression.";
    private static final String RETIRED_PARK_KEY = KEY_PREFIX + "enabled";
    private static final String GROUP_REF_KEY = "ai.chat.exec-enabled";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void seedAndRetirementFilesDefineTheThreeKeysAndTheDeletedRow() throws Exception {
        String seed = readMigrationFile(SEED_FILE);
        assertTrue(seed.contains("'" + KEY_PREFIX + "interval-minutes', '360'"),
                "the cadence must seed at the six-hour factory default");
        assertTrue(seed.contains("'" + KEY_PREFIX + "run-budget-seconds', '1800'"),
                "the round budget must seed at the thirty-minute factory default");
        assertTrue(seed.contains("'" + KEY_PREFIX + "operator-username', 'admin'"),
                "the dialog account must seed to the built-in operator");
        assertTrue(seed.contains("ON CONFLICT (config_key) DO NOTHING"),
                "replay must never overwrite operator-tuned values");
        assertTrue(seed.indexOf("INSERT INTO tp_sys_config") == seed.lastIndexOf("INSERT INTO tp_sys_config"),
                "the seed must carry exactly one INSERT statement");
        String retire = readMigrationFile(RETIRE_FILE);
        assertTrue(retire.contains(
                        "DELETE FROM tp_sys_config WHERE config_key='" + RETIRED_PARK_KEY + "'"),
                "the retirement migration must delete exactly the retired park row");
    }

    @Test
    void slotDatabaseCarriesTheThreeSeededRowsAndNotTheRetiredKey() {
        for (Map.Entry<String, String> expected : factoryDefaults().entrySet()) {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT config_value, value_type, encrypt_flag, group_name, description "
                            + "FROM tp_sys_config WHERE config_key = ?",
                    expected.getKey());
            assertEquals(expected.getValue(), String.valueOf(row.get("config_value")),
                    expected.getKey() + " must hold its factory default");
            assertEquals(0, ((Number) row.get("encrypt_flag")).intValue(),
                    expected.getKey() + " is not a secret row");
            assertNotNull(row.get("description"));
            assertTrue(String.valueOf(row.get("description")).length() >= 20,
                    expected.getKey() + " needs an operator-readable description");
            assertEquals(
                    jdbcTemplate.queryForObject(
                            "SELECT group_name FROM tp_sys_config WHERE config_key = ?",
                            String.class, GROUP_REF_KEY),
                    String.valueOf(row.get("group_name")),
                    expected.getKey() + " must live in the same settings group as other chat keys");
        }
        Integer retiredRows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_sys_config WHERE config_key = ?",
                Integer.class, RETIRED_PARK_KEY);
        assertNotNull(retiredRows);
        assertEquals(0, retiredRows.intValue(),
                "the retired park row must be absent after the retirement replay");
        Integer intTyped = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_sys_config WHERE config_key IN (?, ?, ?) AND value_type = 'int'",
                Integer.class,
                KEY_PREFIX + "interval-minutes", KEY_PREFIX + "run-budget-seconds", GROUP_REF_KEY);
        assertNotNull(intTyped);
        assertEquals(2, intTyped - countIntTypedReference(),
                "cadence and budget rows must declare the int value type");
    }

    @Test
    void replayConvergesOperatorTuningAndTheRetiredKey() throws Exception {
        String seed = readMigrationFile(SEED_FILE);
        int stmtStart = seed.indexOf("INSERT INTO");
        int stmtEnd = seed.lastIndexOf(';');
        assertTrue(stmtStart >= 0 && stmtEnd > stmtStart, "seed must carry one INSERT statement");
        String insertStatement = seed.substring(stmtStart, stmtEnd);
        String retire = readMigrationFile(RETIRE_FILE);
        int deleteStart = retire.indexOf("DELETE FROM");
        assertTrue(deleteStart >= 0, "retirement file must carry the DELETE statement");
        String deleteStatement = retire.substring(deleteStart, retire.indexOf(';', deleteStart));

        String tuned = "tuned-operator-account";
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = ? WHERE config_key = ?",
                tuned, KEY_PREFIX + "operator-username");
        try {
            // The seed insert alone re-materialises the retired row; replaying
            // the retirement statement right after is the upgrade-order
            // convergence the recipe guarantees — no stale park row survives.
            jdbcTemplate.update(insertStatement);
            assertEquals(tuned,
                    jdbcTemplate.queryForObject(
                            "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                            String.class, KEY_PREFIX + "operator-username"),
                    "a replay must not overwrite a tuned account");
            jdbcTemplate.update(deleteStatement);
            assertEquals(0,
                    jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM tp_sys_config WHERE config_key = ?",
                            Integer.class, RETIRED_PARK_KEY),
                    "seed-then-retirement replay must leave the retired row absent");
        } finally {
            jdbcTemplate.update("UPDATE tp_sys_config SET config_value = 'admin' WHERE config_key = ?",
                    KEY_PREFIX + "operator-username");
            jdbcTemplate.update(deleteStatement);
        }
    }

    private Map<String, String> factoryDefaults() {
        return Map.of(
                KEY_PREFIX + "interval-minutes", "360",
                KEY_PREFIX + "run-budget-seconds", "1800",
                KEY_PREFIX + "operator-username", "admin");
    }

    /** The reference key counted by the int-type assertion is itself int; net out. */
    private int countIntTypedReference() {
        Integer ref = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_sys_config WHERE config_key = ? AND value_type = 'int'",
                Integer.class, GROUP_REF_KEY);
        return ref == null ? 0 : ref;
    }

    private String readMigrationFile(String relativePath) throws Exception {
        java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !java.nio.file.Files.isDirectory(root.resolve("db/migration"))) {
            root = root.getParent();
        }
        assertNotNull(root, "repository root with db/migration must be reachable");
        java.nio.file.Path migrationPath = root.resolve(relativePath);
        assertTrue(java.nio.file.Files.exists(migrationPath),
                "the regression key migration file must exist: " + relativePath);
        return java.nio.file.Files.readString(migrationPath);
    }
}
