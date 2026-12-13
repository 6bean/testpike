package com.sixbean.testpike.core.ai.domain.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.ai.api.dto.ScenarioPreviewInfo;
import com.sixbean.testpike.core.ai.api.dto.ScenarioPreviewInput;
import com.sixbean.testpike.core.ai.api.dto.ScenarioPreviewItem;
import com.sixbean.testpike.core.ai.api.dto.ScenarioPreviewResult;
import com.sixbean.testpike.core.ai.domain.component.ScenarioPreviewRefusals;
import com.sixbean.testpike.core.ai.domain.service.ScenarioPreviewService;
import com.sixbean.testpike.core.ai.infrastructure.remote.client.AiServiceScenarioPreviewClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Stage0 scenario preview ledger implementation .
 * <p>One line = one enumeration through the ai-service leg = one stored draft
 * row; the legacy disabled shape (an older peer during a rolling upgrade, the
 * retired door) writes nothing so the old one-case-per-line flow costs zero
 * and drifts zero. Rows keep the ring accounting (rounds,
 * model calls, residual disputes) next to the scenario JSONB so the selection
 * UI can surface a non-converged list honestly.
 */
@Service
public class ScenarioPreviewServiceImpl implements ScenarioPreviewService {

    private final JdbcTemplate jdbcTemplate;
    private final AiServiceScenarioPreviewClient previewClient;
    private final ObjectMapper objectMapper;

    public ScenarioPreviewServiceImpl(JdbcTemplate jdbcTemplate,
                                      AiServiceScenarioPreviewClient previewClient,
                                      ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.previewClient = previewClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public long create(ScenarioPreviewInput input) {
        if (input.requirementText() == null || input.requirementText().isBlank()) {
            throw ScenarioPreviewRefusals.requirementBlank();
        }
        ScenarioPreviewResult result = previewClient.enumerate(input.projectId(),
                input.requirementText(), input.priority(), input.operatorId(), input.seq());
        if (!result.expansionEnabled()) {
            return 0L;
        }
        return jdbcTemplate.queryForObject("""
                INSERT INTO tp_ai_scenario_preview (batch_id, seq, project_id, operator_id,
                    requirement_text, priority, expansion_enabled, scenarios, residual_claims,
                    rounds_used, model_calls, converged)
                VALUES (?, ?, ?, ?, ?, ?, TRUE, ?::jsonb, ?::jsonb, ?, ?, ?)
                RETURNING id
                """, Long.class, input.batchId(), input.seq(), input.projectId(),
                input.operatorId(), input.requirementText(), input.priority(),
                writeJson(result.scenarios()), writeJson(result.residualClaims()),
                result.roundsUsed(), result.modelCalls(), result.converged());
    }

    @Override
    public List<ScenarioPreviewInfo> listByBatch(long batchId) {
        return jdbcTemplate.query("""
                SELECT id, batch_id, seq, project_id, requirement_text, priority,
                       expansion_enabled, scenarios::text, residual_claims::text,
                       rounds_used, model_calls, converged
                FROM tp_ai_scenario_preview WHERE batch_id = ? ORDER BY seq, id
                """, (rs, rowNum) -> new ScenarioPreviewInfo(
                rs.getLong("id"),
                (Long) rs.getObject("batch_id"),
                rs.getInt("seq"),
                rs.getLong("project_id"),
                rs.getString("requirement_text"),
                rs.getInt("priority"),
                rs.getBoolean("expansion_enabled"),
                readItems(rs.getString("scenarios"), batchId),
                readStrings(rs.getString("residual_claims"), batchId),
                rs.getInt("rounds_used"),
                rs.getInt("model_calls"),
                rs.getBoolean("converged")),
                batchId);
    }

    @Override
    public List<Integer> scenarioCountsByBatch(long batchId) {
        return jdbcTemplate.query(
                "SELECT jsonb_array_length(scenarios) FROM tp_ai_scenario_preview "
                        + "WHERE batch_id = ? ORDER BY seq, id",
                (rs, rowNum) -> rs.getInt(1), batchId);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException broken) {
            throw ScenarioPreviewRefusals.serializationFailed();
        }
    }

    private List<ScenarioPreviewItem> readItems(String json, long batchId) {
        try {
            return objectMapper.readerForListOf(ScenarioPreviewItem.class).readValue(json);
        } catch (JsonProcessingException corrupted) {
            throw ScenarioPreviewRefusals.selectionUnreadable(batchId);
        }
    }

    private List<String> readStrings(String json, long batchId) {
        try {
            return objectMapper.readerForListOf(String.class).readValue(json);
        } catch (JsonProcessingException corrupted) {
            throw ScenarioPreviewRefusals.disputesUnreadable(batchId);
        }
    }
}
