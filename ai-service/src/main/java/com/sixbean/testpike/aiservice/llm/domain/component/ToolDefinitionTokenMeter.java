package com.sixbean.testpike.aiservice.llm.domain.component;

import com.sixbean.testpike.aiservice.llm.api.dto.ChatToolDef;

import java.util.List;

/**
 * Serialized cost of a tool-definition set in tokens (name + description +
 * parameter JSON, one line per tool) — the measure the catalog switch and the
 * loop context budget both compare against a context window. One implementation
 * serves both callers: two copies would drift the moment either side changes
 * what "the definition" means.
 */
public final class ToolDefinitionTokenMeter {

    private ToolDefinitionTokenMeter() {
    }

    /**
     * Token cost of {@code tools}; null entries and null functions are skipped,
     * an empty or null list costs nothing.
     */
    public static int measure(TokenEstimator estimator, List<ChatToolDef> tools) {
        if (estimator == null || tools == null || tools.isEmpty()) {
            return 0;
        }
        StringBuilder schemaText = new StringBuilder();
        for (ChatToolDef tool : tools) {
            if (tool == null || tool.function() == null) {
                continue;
            }
            schemaText.append(tool.function().name()).append(' ')
                    .append(tool.function().description() == null
                            ? "" : tool.function().description())
                    .append(tool.function().parameters() == null
                            ? "" : tool.function().parameters().toString())
                    .append('\n');
        }
        return estimator.countTexts(List.of(schemaText.toString()));
    }
}
