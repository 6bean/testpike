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
 * Factory seed contract for the four hot keys that drive the honest-refusal
 * regression round (park switch, cadence, round budget, dialog account).
 *
 * <p>Pins three sides the runner depends on: the seed file defines exactly
 * these keys with the factory defaults the runner falls back to, the slot
 * database carries those rows after replay, and a second execution of the
 * seed never overwrites a value an operator tuned (ON CONFLICT DO NOTHING),
 * so re-running the upgrade stays a zero-write no-op.
 */
@SpringBootTest(classes = CoreApplication.class)
class HonestRefusalRegressionConfigSeedContractTest {

    private static final String SEED_FILE =
            "db/migration/V744__honest_refusal_regression_config_seed.sql";
    private static final String KEY_PREFIX = "ai.chat.honest-regression.";
    private static final String GROUP_REF_KEY = "ai.chat.exec-enabled";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void seedFileDefinesTheFourKeysWithFactoryDefaults() throws Exception {
        String seed = readSeedFile();
        assertTrue(seed.contains("'" + KEY_PREFIX + "enabled', 'true'"),
                "the park switch must ship open (factory default true)");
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
    }

    @Test
    void slotDatabaseCarriesTheFourSeededRows() {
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
        Integer intTyped = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_sys_config WHERE config_key IN (?, ?, ?) AND value_type = 'int'",
                Integer.class,
                KEY_PREFIX + "interval-minutes", KEY_PREFIX + "run-budget-seconds", GROUP_REF_KEY);
        assertNotNull(intTyped);
        assertEquals(2, intTyped - countIntTypedReference(),
                "cadence and budget rows must declare the int value type");
    }

    @Test
    void secondReplayKeepsOperatorTunedValues() throws Exception {
        String seed = readSeedFile();
        int stmtStart = seed.indexOf("INSERT INTO");
        int stmtEnd = seed.lastIndexOf(';');
        assertTrue(stmtStart >= 0 && stmtEnd > stmtStart, "seed must carry one INSERT statement");
        String insertStatement = seed.substring(stmtStart, stmtEnd);

        String tuned = "tuned-operator-account";
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = ? WHERE config_key = ?",
                tuned, KEY_PREFIX + "operator-username");
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = 'false' WHERE config_key = ?",
                KEY_PREFIX + "enabled");
        try {
            jdbcTemplate.update(insertStatement);
            assertEquals(tuned,
                    jdbcTemplate.queryForObject(
                            "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                            String.class, KEY_PREFIX + "operator-username"),
                    "a replay must not overwrite a tuned account");
            assertEquals("false",
                    jdbcTemplate.queryForObject(
                            "SELECT config_value FROM tp_sys_config WHERE config_key = ?",
                            String.class, KEY_PREFIX + "enabled"),
                    "a replay must not re-open a switch the operator parked");
        } finally {
            jdbcTemplate.update("UPDATE tp_sys_config SET config_value = 'admin' WHERE config_key = ?",
                    KEY_PREFIX + "operator-username");
            jdbcTemplate.update("UPDATE tp_sys_config SET config_value = 'true' WHERE config_key = ?",
                    KEY_PREFIX + "enabled");
        }
    }

    private Map<String, String> factoryDefaults() {
        return Map.of(
                KEY_PREFIX + "enabled", "true",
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

    private String readSeedFile() throws Exception {
        java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !java.nio.file.Files.isDirectory(root.resolve("db/migration"))) {
            root = root.getParent();
        }
        assertNotNull(root, "repository root with db/migration must be reachable");
        java.nio.file.Path seedPath = root.resolve(SEED_FILE);
        assertTrue(java.nio.file.Files.exists(seedPath),
                "the factory seed migration for the regression keys must exist: " + SEED_FILE);
        return java.nio.file.Files.readString(seedPath);
    }
}
