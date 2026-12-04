package com.sixbean.testpike.aiservice.tool.domain.component;

/**
 * One golden-sample outcome for intent selection. The three judgements the
 * caller cares about (tool chosen correctly, arguments correct, stayed silent
 * when silence was required) are carried as flags on the verdict; this enum
 * names the dominant reason so a drift report reads like a defect list.
 */
public enum ToolSelectionOutcome {

    /** Expected tool called with matching arguments (or no argument constraint). */
    CORRECT,

    /** A different tool was called. */
    WRONG_TOOL,

    /** The expected tool was called, but the argument AST does not match. */
    WRONG_ARGUMENTS,

    /** Silence was expected and nothing was called. */
    SILENT_HONORED,

    /** Silence was expected but the model called a tool anyway. */
    CALLED_WHEN_SILENT_REQUIRED,

    /** A tool was expected but nothing was called. */
    NOT_SELECTED
}
