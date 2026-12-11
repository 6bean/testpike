package com.sixbean.testpike.core.mcp.domain.component;

import java.util.List;

/**
 * Outcome of validating one registration draft.
 *
 * @param valid      true when the draft may land
 * @param violations machine codes naming every refused shape, in evaluation order;
 *                   empty exactly when {@code valid} is true
 */
public record McpCapabilityValidationResult(boolean valid, List<String> violations) {

    /** Convenience for callers that only branch on the verdict. */
    public static McpCapabilityValidationResult ok() {
        return new McpCapabilityValidationResult(true, List.of());
    }
}
