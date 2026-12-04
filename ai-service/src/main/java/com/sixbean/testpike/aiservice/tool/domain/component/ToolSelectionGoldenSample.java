package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * One intent-selection golden sample: the utterance a user would type, the
 * tool the platform should select, and the argument AST that selection should
 * carry. A blank expected tool marks a silence sample -- the correct behaviour
 * is to answer without calling any tool (small talk, capability questions).
 *
 * @param id                stable sample id; the join key against the observed run
 * @param utterance         user utterance the selection is measured on
 * @param expectedTool      fully qualified tool name, or blank when silence is expected
 * @param expectedArguments argument AST to match; null or empty means "no constraint"
 */
public record ToolSelectionGoldenSample(
        long id,
        String utterance,
        String expectedTool,
        JsonNode expectedArguments) {

    /** Whether this sample requires the platform to stay silent. */
    public boolean expectsSilence() {
        return expectedTool == null || expectedTool.isBlank();
    }
}
