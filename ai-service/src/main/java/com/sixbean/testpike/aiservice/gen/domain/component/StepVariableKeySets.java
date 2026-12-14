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

    /**
     * Revision-round guide line over the two key sets: the plaintext-credential
     * rejection tells the model to switch to {@code {{ENV:key}}} /
     * {@code {{DATA:key}}} placeholders, and this line is the part it was never
     * shown — the project's real key names, so a targeted revision can pick a
     * resolvable key instead of repeating the literal (the rejection otherwise
     * self-heals into the same rejection). Rendered only from a readable load;
     * an unreadable source never gets here (no fake guide).
     * <p>
     * A project with no keys at all gets a different sentence: locking the
     * model onto an empty reference set is unsatisfiable by construction, so
     * every revision round would keep the literal (observed live on a batch
     * task). That side instead routes the repair to the honest manual-refinement
     * mark and names the two entries where keys are created. A half-empty
     * surface keeps the locked list on the readable side and explicitly forbids
     * the placeholder shape of the empty side.
     *
     * @param sets the loaded key surface (non-null — callers guard first)
     * @return one prompt line: either the usable key list or the empty-surface
     *         repair route
     */
    public static String keySurfaceGuide(KeySets sets) {
        boolean envEmpty = sets.envKeys() == null || sets.envKeys().isEmpty();
        boolean dataEmpty = sets.dataKeys() == null || sets.dataKeys().isEmpty();
        if (envEmpty && dataEmpty) {
            return "项目本单暂无可引用的真实变量键：口令/凭据整改禁写明文字面值、也禁自造键名占位符——" // no-cjk-keep: zh guide line sent to the LLM provider (business traffic, not UI copy)
                    + "可行修法是在该步值位写 {{REFINE:用途说明}} 标注需人工精化后照常提交（人工精化并评审放行后才能派发执行），" // no-cjk-keep: zh guide line sent to the LLM provider (business traffic, not UI copy)
                    + "或先到项目详情「环境配置」→「环境参数」与「自动造数」→「数据池」配置键后重新发起生成。"; // no-cjk-keep: zh guide line sent to the LLM provider (business traffic, not UI copy)
        }
        return "项目本单可用的真实变量键面（口令/凭据整改只能引用下列键名，禁明文字面值、禁自造键名）：" // no-cjk-keep: zh guide line sent to the LLM provider (business traffic, not UI copy)
                + "环境参数键=" + joinOrForbid(sets.envKeys(), "{{ENV:键名}}") // no-cjk-keep: zh guide line sent to the LLM provider (business traffic, not UI copy)
                + "；数据池键=" + joinOrForbid(sets.dataKeys(), "{{DATA:键名}}") + "。"; // no-cjk-keep: zh guide line sent to the LLM provider (business traffic, not UI copy)
    }

    private static String joinOrForbid(Set<String> keys, String placeholderShape) {
        return keys == null || keys.isEmpty()
                ? "本单未配置（该侧禁引用 " + placeholderShape + "）" // no-cjk-keep: zh empty-side marker in the LLM guide line
                : String.join("、", keys); // no-cjk-keep: zh enumeration separator in the LLM guide line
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
