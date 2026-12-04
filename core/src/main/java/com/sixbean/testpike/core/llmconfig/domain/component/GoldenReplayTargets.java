package com.sixbean.testpike.core.llmconfig.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.prompt.domain.component.PromptTemplateStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Single-source discovery of golden replay targets from the golden-pack
 * registry: every domain whose pack entry is valid (setName + version&gt;0)
 * crossed with that domain's released (FULL) template families.
 *
 * <p>Two dispatch faces consume this component and must never carry private
 * copies of the query — the event-driven route-axis trigger
 * ({@link GoldenRebindReplayTrigger}) and the periodic pipeline-axis
 * scheduler (GoldenPipelineReplayScheduler in the behavior domain). Reads are
 * live per call (no cache), so a hot edit of the registry takes effect on the
 * next scan without a restart.</p>
 */
@Component
public class GoldenReplayTargets {

    /**
     * Golden-pack registry key. Cross-service counterpart = ai-service
     * GoldenReplayServiceImpl.KEY_PACK_MAPPING (modules cannot share the class;
     * the registry row itself is single-source in tp_sys_config).
     */
    static final String KEY_PACK_MAPPING = "ai.behavior.golden-pack.mapping";

    private final ConfigService configService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public GoldenReplayTargets(ConfigService configService, JdbcTemplate jdbcTemplate,
                               ObjectMapper objectMapper) {
        this.configService = configService;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * Registered domains crossed with each domain's released (FULL) template
     * families; malformed or unregistered entries are skipped.
     */
    public List<RouteReplayTarget> registeredTargets() throws Exception {
        String raw = configService.getValue(KEY_PACK_MAPPING, "{}");
        JsonNode root = objectMapper.readTree(raw);
        List<RouteReplayTarget> targets = new ArrayList<>();
        var fields = root.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            String domain = entry.getKey();
            String setName = entry.getValue().path("setName").asText(null);
            int version = entry.getValue().path("version").asInt(0);
            if (domain == null || domain.isBlank() || setName == null || setName.isBlank()
                    || version <= 0) {
                continue;
            }
            List<String> families = jdbcTemplate.queryForList(
                    "SELECT DISTINCT name FROM tp_prompt_template WHERE domain = ? AND status = ?",
                    String.class, domain, PromptTemplateStatus.FULL);
            for (String family : families) {
                targets.add(new RouteReplayTarget(domain, family));
            }
        }
        return targets;
    }
}
