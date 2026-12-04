package com.sixbean.testpike.aiservice.tool.domain.component;

/**
 * Verdict for one golden sample: which judgement broke, plus the three flags
 * kept separate so an aggregate report can count each axis on its own.
 *
 * @param sampleId        golden sample judged
 * @param outcome         dominant reason, named for the drift report
 * @param toolMatched     the expected tool was the one called
 * @param argumentsMatched argument AST matched (only meaningful when the tool matched)
 * @param silenceHonored  for silence samples: nothing was called; for tool
 *                        samples: not applicable, reads true
 */
public record ToolSelectionCaseVerdict(
        long sampleId,
        ToolSelectionOutcome outcome,
        boolean toolMatched,
        boolean argumentsMatched,
        boolean silenceHonored) {

    /** Whether this case counts as correct end to end. */
    public boolean passed() {
        return outcome == ToolSelectionOutcome.CORRECT
                || outcome == ToolSelectionOutcome.SILENT_HONORED;
    }
}
