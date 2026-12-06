package com.sixbean.testpike.core.cases.domain.component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single-source loader of the project key catalog that plain-language
 * reference auto-assembly decorates against (ENV keys from
 * every environment config_json of the project, DATA keys from enabled pool
 * items, CRED keys from enabled credentials).
 *
 * <p>Why a dedicated door: every consumer (draft assembly, save-gate hints,
 * future gen wiring) must see exactly the same spellings the resolvers will
 * accept; reading each table ad hoc per caller is the drift the reference
 * ledger exists to prevent. The loader never invents keys and never returns
 * retired families — the shape is handed to
 * {@link PlainReferenceAutoAssembler#catalogOf(List, List, List)}, which
 * refuses unknown heads.
 *
 * <p>Boundary: a malformed environment config_json is refused with the
 * project named instead of being skipped, because silently dropping a family
 * would hide author-time keys from the assembler and weaken the save gate.
 */
@Component
public class ProjectReferenceKeyCatalog {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public ProjectReferenceKeyCatalog(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * Family (ENV / DATA / CRED) to sorted key spellings for one project.
     *
     * @param project owning project id
     * @return three-family catalog ready for the assembler
     */
    public Map<String, List<String>> keysByFamily(long project) {
        return PlainReferenceAutoAssembler.catalogOf(
                envKeys(project), dataKeys(project), credKeys(project));
    }

    private List<String> envKeys(long project) {
        List<String> configs = jdbc.queryForList(
                "SELECT config_json::text FROM tp_project_env WHERE project_id = ?",
                String.class, project);
        Set<String> keys = new LinkedHashSet<>();
        for (String config : configs) {
            keys.addAll(topLevelKeys(config, project));
        }
        return sorted(keys);
    }

    private List<String> dataKeys(long project) {
        List<String> names = jdbc.queryForList(
                "SELECT DISTINCT name FROM tp_data_pool_item WHERE project_id = ? AND status = 1",
                String.class, project);
        return sorted(nonBlank(names));
    }

    private List<String> credKeys(long project) {
        List<String> keys = jdbc.queryForList(
                "SELECT DISTINCT cred_key FROM tp_credential WHERE project_id = ? AND status = 1",
                String.class, project);
        return sorted(nonBlank(keys));
    }

    private Set<String> topLevelKeys(String configJson, long project) {
        if (configJson == null || configJson.isBlank()) {
            return Set.of();
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(configJson);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("environment configuration of project " + project
                    + " is not valid JSON; open Project settings / Environments and repair it", e);
        }
        if (!root.isObject()) {
            throw new IllegalStateException("environment configuration of project " + project
                    + " must be a JSON object of parameter keys and values");
        }
        Set<String> keys = new LinkedHashSet<>();
        root.fieldNames().forEachRemaining(keys::add);
        return keys;
    }

    private static List<String> nonBlank(List<String> values) {
        List<String> kept = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                kept.add(value);
            }
        }
        return kept;
    }

    private static List<String> sorted(Collection<String> values) {
        List<String> ordered = new ArrayList<>(values);
        ordered.sort(String::compareTo);
        return ordered;
    }
}
