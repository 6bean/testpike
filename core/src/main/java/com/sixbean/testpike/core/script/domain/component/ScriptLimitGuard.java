package com.sixbean.testpike.core.script.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.AiScriptLimitsReader;
import org.springframework.stereotype.Component;


@Component
public class ScriptLimitGuard {

    private final AiScriptLimitsReader limitsReader;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ScriptLimitGuard(AiScriptLimitsReader limitsReader) {
        this.limitsReader = limitsReader;
    }

    
    public void check(String actionJson) {
        JsonNode root;
        try {
            root = objectMapper.readTree(actionJson);
        } catch (Exception e) {
            throw new ServiceException(ScriptValidationGuidance.INVALID_ACTION_JSON, BizErrorCode.VALIDATION_ERROR);
        }
        if (root == null || !root.isObject()) {
            throw new ServiceException(ScriptValidationGuidance.INVALID_ACTION_JSON, BizErrorCode.VALIDATION_ERROR);
        }
        JsonNode steps = root.path("steps");
        if (!steps.isArray()) {
            return;
        }
        ScriptWalkCounts counts = new ScriptWalkCounts();
        walk(steps, 1, counts);
        int maxSteps = limitsReader.maxSteps();
        if (counts.nodes > maxSteps) {
            throw ScriptLimitRefusals.stepsExceeded(counts.nodes, maxSteps);
        }
        int maxLoop = limitsReader.maxLoop();
        if (counts.loops > maxLoop) {
            throw ScriptLimitRefusals.loopsExceeded(counts.loops, maxLoop);
        }
        int maxDepth = limitsReader.maxNestDepth();
        if (counts.maxDepth > maxDepth) {
            throw ScriptLimitRefusals.depthExceeded(counts.maxDepth, maxDepth);
        }
    }

 
    private void walk(JsonNode stepArray, int depth, ScriptWalkCounts counts) {
        if (depth > 1000) {
            throw ScriptLimitRefusals.depthHardCap();
        }
        for (JsonNode step : stepArray) {
            if (!step.isObject()) {
                continue;
            }
            counts.nodes++;
            counts.maxDepth = Math.max(counts.maxDepth, depth);
            if ("loop".equals(step.path("action").asText())) {
                counts.loops++;
            }
            walkChildren(step.path("steps"), depth, counts);
            walkChildren(step.path("elseSteps"), depth, counts);
        }
    }

    private void walkChildren(JsonNode child, int depth, ScriptWalkCounts counts) {
        if (child.isArray()) {
            walk(child, depth + 1, counts);
        }
    }
}
