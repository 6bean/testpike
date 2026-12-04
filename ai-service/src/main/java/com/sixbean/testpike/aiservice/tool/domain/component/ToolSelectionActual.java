package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * What the platform actually selected for one golden sample. A sample with no
 * actual row is how "the model called nothing" is expressed -- absence is a
 * measured outcome, never a skipped case.
 *
 * @param sampleId  golden sample this selection answers
 * @param toolName  selected tool name; blank or null reads as "no call"
 * @param arguments argument AST the selection carried, or null when none
 */
public record ToolSelectionActual(
        long sampleId,
        String toolName,
        JsonNode arguments) {

    /** Whether the selection count as "nothing was called". */
    public boolean calledNothing() {
        return toolName == null || toolName.isBlank();
    }
}
