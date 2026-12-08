package com.sixbean.testpike.core.support;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Contract test for the shipped-config snapshot guard: rows captured before a
 * fixture window must come back field-for-field when the window closes, rows
 * that did not exist at capture time must be removed again, and the in-process
 * cache entries must follow the same truth (the holder never re-reads the DB
 * on a miss, so a restore that skipped the cache would leave later classes in
 * the same JVM reading a phantom-absent key).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class SysConfigRowSnapshotTest {

    private static final String PRESENT_KEY = "test.support.snapshot-present";
    private static final String ABSENT_KEY = "test.support.snapshot-absent";

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ConfigCacheHolder configCacheHolder;

    @AfterEach
    void dropOwnFixtureRows() {
        // Only the two sentinel keys this class itself created travel here.
        jdbcTemplate.update("DELETE FROM tp_sys_config WHERE config_key = ?", PRESENT_KEY);
        jdbcTemplate.update("DELETE FROM tp_sys_config WHERE config_key = ?", ABSENT_KEY);
        configCacheHolder.remove(PRESENT_KEY);
        configCacheHolder.remove(ABSENT_KEY);
    }

    @Test
    void captureClearRestoreReturnsTheShippedRowAndCacheEntry() {
        seed(PRESENT_KEY, "7");
        SysConfigRowSnapshot snapshot = SysConfigRowSnapshot.captureAndClear(
                jdbcTemplate, configCacheHolder, List.of(PRESENT_KEY, ABSENT_KEY));
        assertEquals(0, rowCount(PRESENT_KEY), "captureAndClear drops the captured row");
        configCacheHolder.put(PRESENT_KEY, "7");

        // Simulate fixture drift inside the window: the captured key mutates and
        // the key that was absent at capture time gets created by the fixture.
        seed(PRESENT_KEY, "99");
        seed(ABSENT_KEY, "created-by-fixture");

        snapshot.restore(jdbcTemplate, configCacheHolder);

        assertEquals("7", valueOf(PRESENT_KEY), "captured row returns byte-identical");
        assertEquals("support-test", groupOf(PRESENT_KEY));
        assertEquals(0, rowCount(ABSENT_KEY),
                "a key absent at capture time must not survive the window");
        assertEquals("7", configCacheHolder.get(PRESENT_KEY),
                "restore must re-seat the cache entry (the holder is never re-read from DB)");
        assertNull(configCacheHolder.get(ABSENT_KEY));
    }

    private void seed(String key, String value) {
        jdbcTemplate.update("INSERT INTO tp_sys_config (config_key, config_value, group_name, value_type, encrypt_flag, description) VALUES (?, ?, 'support-test', 'int', 0, 'snapshot contract fixture') ON CONFLICT (config_key) DO UPDATE SET config_value = EXCLUDED.config_value", key, value);
    }

    private int rowCount(String key) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_sys_config WHERE config_key = ?", Integer.class, key);
    }

    private String valueOf(String key) {
        return jdbcTemplate.queryForObject(
                "SELECT config_value FROM tp_sys_config WHERE config_key = ?", String.class, key);
    }

    private String groupOf(String key) {
        return jdbcTemplate.queryForObject(
                "SELECT group_name FROM tp_sys_config WHERE config_key = ?", String.class, key);
    }
}
