package com.sixbean.testpike.core.support;

import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Snapshot-and-restore guard for shipped tp_sys_config rows around a fixture
 * window. Tests legitimately flip or drop a hot key to exercise the fallback
 * branch, but an unconditional teardown DELETE removes the factory seed row
 * from the shared dev database: every later class in the same surefire JVM
 * then reads a vanished key and the whole config-driven family cascades red
 * (observed live: the shipped-row wipe in one fixture class turned six
 * unrelated appauto suites red inside one full unit window).
 *
 * <p>The guard captures the shipped rows (all six business columns) before
 * the window and rewrites them field-for-field on close. Keys that were absent
 * at capture time are treated the other way round: a fixture may create them,
 * and the close window deletes them again, so only rows the fixture itself
 * invented ever leave. Because ConfigCacheHolder never re-reads the database
 * on a miss, the same truth is pushed into the in-process cache (put for a
 * restored row, remove for a key that stays absent), which keeps later classes
 * in the shared JVM consistent with the restored database state.
 *
 * <p>Row identity: restore is a delete-then-insert, so the surrogate id of a
 * re-inserted shipped row may differ from the original; no foreign key and no
 * baseline check depends on that id (verified against the schema at write time
 * — nothing references tp_sys_config(id)).
 */
public final class SysConfigRowSnapshot {

    private static final String COLUMNS =
            "config_key, config_value, group_name, value_type, encrypt_flag, description";

    /** Captured row per requested key; a null value means "the key did not exist". */
    private final Map<String, Map<String, Object>> rowsByKey;

    private SysConfigRowSnapshot(Map<String, Map<String, Object>> rowsByKey) {
        this.rowsByKey = rowsByKey;
    }

    /** Capture the current shipped rows for {@code keys} without touching anything. */
    public static SysConfigRowSnapshot capture(JdbcTemplate jdbcTemplate, Collection<String> keys) {
        Map<String, Map<String, Object>> rows = new LinkedHashMap<>();
        for (String key : keys) {
            rows.put(key, jdbcTemplate.query(
                    "SELECT " + COLUMNS + " FROM tp_sys_config WHERE config_key = ?",
                    (ResultSetExtractor<Map<String, Object>>) rs -> rs.next() ? readRow(rs) : null,
                    key));
        }
        return new SysConfigRowSnapshot(rows);
    }

    /** Capture, then drop the rows and their cache entries (the "key absent" posture). */
    public static SysConfigRowSnapshot captureAndClear(JdbcTemplate jdbcTemplate,
                                                       ConfigCacheHolder cacheHolder,
                                                       Collection<String> keys) {
        SysConfigRowSnapshot snapshot = capture(jdbcTemplate, keys);
        for (String key : keys) {
            jdbcTemplate.update("DELETE FROM tp_sys_config WHERE config_key = ?", key);
            cacheHolder.remove(key);
        }
        return snapshot;
    }

    /** Rewrite every captured key to its pre-window truth, database and cache alike. */
    public void restore(JdbcTemplate jdbcTemplate, ConfigCacheHolder cacheHolder) {
        for (Map.Entry<String, Map<String, Object>> entry : rowsByKey.entrySet()) {
            String key = entry.getKey();
            jdbcTemplate.update("DELETE FROM tp_sys_config WHERE config_key = ?", key);
            Map<String, Object> row = entry.getValue();
            if (row == null) {
                cacheHolder.remove(key);
                continue;
            }
            jdbcTemplate.update("INSERT INTO tp_sys_config (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?)",
                    row.get("config_key"), row.get("config_value"), row.get("group_name"),
                    row.get("value_type"), row.get("encrypt_flag"), row.get("description"));
            Object value = row.get("config_value");
            if (value == null) {
                cacheHolder.remove(key);
            } else {
                cacheHolder.put(key, String.valueOf(value));
            }
        }
    }

    private static Map<String, Object> readRow(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("config_key", rs.getString(1));
        row.put("config_value", rs.getString(2));
        row.put("group_name", rs.getString(3));
        row.put("value_type", rs.getString(4));
        row.put("encrypt_flag", rs.getObject(5));
        row.put("description", rs.getString(6));
        return row;
    }
}
