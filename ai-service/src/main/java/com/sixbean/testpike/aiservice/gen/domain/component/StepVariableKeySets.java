package com.sixbean.testpike.aiservice.gen.domain.component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Read gate for the two key sets the template-variable guard compares against.
 * <p>
 * The executor resolves {@code {{ENV:key}}} from the environment rows' params
 * section and {@code {{DATA:key}}} from the project's data pool item names, so
 * those are the two sources read here — the same tables and the same section
 * name the dispatch assembly uses, no third shape invented.
 * <p>
 * Generation is project-level: the target environment is not chosen at
 * generation time, so the environment set is the union over the project's
 * environment rows. A project whose pool item is defined for one environment
 * therefore passes at generation time and is narrowed by the environment
 * specific dispatch check.
 * <p>
 * Read failures answer {@code null} (unknown) instead of an empty set: an
 * empty set would turn a door outage into "every reference is undefined" and
 * reject healthy generations, while swallowing the outage silently would be
 * the fake green this guard exists to stop. The caller journals the outage and
 * keeps the legacy behaviour for that run.
 */
@Component
public final class StepVariableKeySets {

    private static final Logger log = LoggerFactory.getLogger(StepVariableKeySets.class);

    /** Section of the environment config that carries the {{ENV:key}} values. */
    private static final String PARAMS_SECTION = "params";

    private static final String ENV_CONFIG_SQL =
            "SELECT config_json::text FROM tp_project_env WHERE project_id = :pid ORDER BY id";

    private static final String DATA_NAME_SQL =
            "SELECT DISTINCT name FROM tp_data_pool_item"
                    + " WHERE project_id = :pid AND status = 1 AND name IS NOT NULL"
                    + " ORDER BY name";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final NamedParameterJdbcTemplate jdbc;

    public StepVariableKeySets(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Both key sets of one project; null = the source could not be read. */
    public record KeySets(Set<String> envKeys, Set<String> dataKeys) {
    }

    /**
     * Read both key sets of the project.
     *
     * @return the sets, or {@code null} when the read failed (never an empty
     *         set standing in for an outage)
     */
    public KeySets load(long projectId) {
        MapSqlParameterSource params = new MapSqlParameterSource("pid", projectId);
        try {
            List<String> configs = jdbc.queryForList(ENV_CONFIG_SQL, params, String.class);
            Set<String> envKeys = envKeysOfAll(configs);
            List<String> names = jdbc.queryForList(DATA_NAME_SQL, params, String.class);
            Set<String> dataKeys = new LinkedHashSet<>();
            for (String name : names) {
                if (name != null && !name.isBlank()) {
                    dataKeys.add(name.trim());
                }
            }
            return new KeySets(envKeys, dataKeys);
        } catch (RuntimeException doorDown) {
            log.warn("Template variable key source unreachable, guard skipped for this run projectId={} reason={}",
                    projectId, doorDown.getMessage());
            return null;
        }
    }

    /** True when the source was read; a null answer is unknown, not empty. */
    public static boolean known(KeySets sets) {
        return sets != null;
    }

    /** Union of the params section keys over every environment config row. */
    public static Set<String> envKeysOfAll(List<String> configs) {
        Set<String> keys = new LinkedHashSet<>();
        if (configs != null) {
            for (String config : configs) {
                keys.addAll(envKeysOf(config));
            }
        }
        return keys;
    }

    /** Params section keys of one environment config row. */
    public static Set<String> envKeysOf(String configJson) {
        Set<String> keys = new LinkedHashSet<>();
        if (configJson == null || configJson.isBlank()) {
            return keys;
        }
        JsonNode params;
        try {
            params = MAPPER.readTree(configJson).path(PARAMS_SECTION);
        } catch (Exception malformed) {
            // A row that does not parse carries no readable key: the row is
            // skipped, the guard still sees the keys of the remaining rows.
            return keys;
        }
        if (!params.isObject()) {
            return keys;
        }
        params.fieldNames().forEachRemaining(keys::add);
        return keys;
    }
}
