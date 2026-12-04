package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.config.domain.component.ConfigCipher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Idle data-pool values of one project and environment keyed by pool item name.
 *
 * <p>Items without a name cannot be referenced by {@code {{DATA:key}}}, and only
 * enabled rows are returned. Decryption mirrors the pool API (same cipher), so
 * the dispatch assembly and the pre-dispatch template gate read one
 * implementation instead of two.
 */
@Component
public class ApiDataPoolReads {

    private final NamedParameterJdbcTemplate namedJdbc;
    private final ConfigCipher configCipher;

    public ApiDataPoolReads(NamedParameterJdbcTemplate namedJdbc, ConfigCipher configCipher) {
        this.namedJdbc = namedJdbc;
        this.configCipher = configCipher;
    }

    public Map<String, String> valuesOf(long projectId, Long envId) {
        if (envId == null) {
            return Map.of();
        }
        List<Map<String, Object>> rows = namedJdbc.queryForList("""
                SELECT name, value FROM tp_data_pool_item
                WHERE project_id = :pid AND env_id = :eid AND status = 1 AND name IS NOT NULL
                """, new MapSqlParameterSource().addValue("pid", projectId).addValue("eid", envId));
        Map<String, String> out = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String raw = row.get("value") == null ? "" : String.valueOf(row.get("value"));
            String plain;
            try {
                plain = configCipher.isEnabled() ? configCipher.decrypt(raw) : raw;
            } catch (RuntimeException e) {
                plain = "";
            }
            out.put(String.valueOf(row.get("name")), plain);
        }
        return out;
    }
}
