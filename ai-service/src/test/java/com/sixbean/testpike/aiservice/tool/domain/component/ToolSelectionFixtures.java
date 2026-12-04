package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Shared fixtures for the intent-selection tests: one mapper and one JSON
 * reader so the same boilerplate is not copied per test class.
 */
final class ToolSelectionFixtures {

    static final ObjectMapper MAPPER = new ObjectMapper();

    private ToolSelectionFixtures() {
    }

    static JsonNode json(String raw) {
        try {
            return MAPPER.readTree(raw);
        } catch (Exception e) {
            throw new IllegalStateException("bad fixture json", e);
        }
    }
}
