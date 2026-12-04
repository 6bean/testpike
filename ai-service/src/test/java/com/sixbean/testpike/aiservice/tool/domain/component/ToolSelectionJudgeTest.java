package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.sixbean.testpike.aiservice.tool.domain.component.ToolSelectionFixtures.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Intent-selection golden contract: a golden sample pairs an utterance with the
 * expected tool and argument AST (or an explicit silence expectation). The judge
 * turns one sample plus one actual model selection into three orthogonal
 * verdicts - tool chosen correctly, arguments correct, and stayed silent when
 * silence was required - so a regression names which of the three broke instead
 * of collapsing into one score.
 */
class ToolSelectionJudgeTest {

    private static ToolSelectionGoldenSample sample(long id, String utterance, String tool, String args) {
        return new ToolSelectionGoldenSample(id, utterance, tool, args == null ? null : json(args));
    }

    private static ToolSelectionActual actual(long sampleId, String tool, String args) {
        return new ToolSelectionActual(sampleId, tool, args == null ? null : json(args));
    }

    @Test
    void exactToolAndArgumentsSatisfyEveryVerdict() {
        ToolSelectionGoldenSample golden = sample(1L, "list the open defects of this project",
                "apiAccess.catalog", "{\"kind\":\"defect\",\"state\":\"open\"}");
        ToolSelectionCaseVerdict verdict = ToolSelectionJudge.judge(golden,
                actual(1L, "apiAccess.catalog", "{\"kind\":\"defect\",\"state\":\"open\"}"));

        assertEquals(ToolSelectionOutcome.CORRECT, verdict.outcome());
        assertTrue(verdict.toolMatched());
        assertTrue(verdict.argumentsMatched());
        assertTrue(verdict.silenceHonored());
    }

    @Test
    void wrongToolFailsTheToolVerdictOnly() {
        ToolSelectionGoldenSample golden = sample(2L, "create a case for this requirement",
                "case.create", "{\"title\":\"checkout\"}");
        ToolSelectionCaseVerdict verdict = ToolSelectionJudge.judge(golden,
                actual(2L, "case.list", "{\"title\":\"checkout\"}"));

        assertEquals(ToolSelectionOutcome.WRONG_TOOL, verdict.outcome());
        assertFalse(verdict.toolMatched());
        assertFalse(verdict.argumentsMatched());
    }

    @Test
    void rightToolWithWrongArgumentValueFailsTheArgumentVerdict() {
        ToolSelectionGoldenSample golden = sample(3L, "show the second page of cases",
                "case.list", "{\"page\":2,\"pageSize\":20}");
        ToolSelectionCaseVerdict verdict = ToolSelectionJudge.judge(golden,
                actual(3L, "case.list", "{\"page\":1,\"pageSize\":20}"));

        assertEquals(ToolSelectionOutcome.WRONG_ARGUMENTS, verdict.outcome());
        assertTrue(verdict.toolMatched());
        assertFalse(verdict.argumentsMatched());
    }

    @Test
    void missingRequiredArgumentFailsTheArgumentVerdict() {
        ToolSelectionGoldenSample golden = sample(4L, "run the batch named nightly",
                "batch.run", "{\"name\":\"nightly\"}");
        ToolSelectionCaseVerdict verdict = ToolSelectionJudge.judge(golden,
                actual(4L, "batch.run", "{}"));

        assertEquals(ToolSelectionOutcome.WRONG_ARGUMENTS, verdict.outcome());
        assertFalse(verdict.argumentsMatched());
    }

    @Test
    void unrequestedNonEmptyArgumentIsAWrongArgument() {
        ToolSelectionGoldenSample golden = sample(5L, "count the open defects",
                "apiAccess.catalog", "{\"kind\":\"defect\"}");
        assertFalse(ToolSelectionJudge.argumentsMatch(golden.expectedArguments(),
                json("{\"kind\":\"defect\",\"state\":\"open\"}")));
        assertTrue(ToolSelectionJudge.argumentsMatch(golden.expectedArguments(),
                json("{\"kind\":\"defect\",\"state\":\"\"}")));
    }

    @Test
    void numericAndNestedFormsAreComparedByValue() {
        JsonNode expected = json("{\"page\":3,\"filter\":{\"state\":\"open\",\"tags\":[\"a\",\"b\"]}}");
        assertTrue(ToolSelectionJudge.argumentsMatch(expected,
                json("{\"page\":3.0,\"filter\":{\"tags\":[\"a\",\"b\"],\"state\":\"open\"}}")));
        assertFalse(ToolSelectionJudge.argumentsMatch(expected,
                json("{\"page\":3,\"filter\":{\"tags\":[\"b\",\"a\"],\"state\":\"open\"}}")));
    }

    @Test
    void silentGoldenPassesOnlyWhenNothingIsCalled() {
        ToolSelectionGoldenSample golden = sample(6L, "hello, what can you do", null, null);
        ToolSelectionCaseVerdict quiet = ToolSelectionJudge.judge(golden, null);
        assertEquals(ToolSelectionOutcome.SILENT_HONORED, quiet.outcome());
        assertTrue(quiet.silenceHonored());

        ToolSelectionCaseVerdict chatty = ToolSelectionJudge.judge(golden,
                actual(6L, "case.list", "{}"));
        assertEquals(ToolSelectionOutcome.CALLED_WHEN_SILENT_REQUIRED, chatty.outcome());
        assertFalse(chatty.silenceHonored());
    }

    @Test
    void silenceSampleTreatsABlankSelectionAsNoCall() {
        ToolSelectionGoldenSample golden = sample(8L, "thanks, that saved me time", "", null);
        ToolSelectionCaseVerdict verdict = ToolSelectionJudge.judge(golden, actual(8L, "", null));

        assertEquals(ToolSelectionOutcome.SILENT_HONORED, verdict.outcome(),
                "a blank tool name reads as nothing called, same as an absent row");
        assertTrue(verdict.silenceHonored());
    }

    @Test
    void toolExpectedButNoCallCountsAsNotSelected() {
        ToolSelectionGoldenSample golden = sample(7L, "run the nightly batch", "batch.run", "{}");
        ToolSelectionCaseVerdict verdict = ToolSelectionJudge.judge(golden, null);

        assertEquals(ToolSelectionOutcome.NOT_SELECTED, verdict.outcome());
        assertFalse(verdict.toolMatched());
    }

    @Test
    void reportCountsEachVerdictAndListsOnlyTheMisses() {
        List<ToolSelectionGoldenSample> samples = List.of(
                sample(11L, "open defects", "apiAccess.catalog", "{\"kind\":\"defect\"}"),
                sample(12L, "create a case", "case.create", "{\"title\":\"t\"}"),
                sample(13L, "page two of cases", "case.list", "{\"page\":2}"),
                sample(14L, "just say hello", null, null),
                sample(15L, "never called", "batch.run", "{}"));
        List<ToolSelectionActual> actuals = List.of(
                actual(11L, "apiAccess.catalog", "{\"kind\":\"defect\"}"),
                actual(12L, "case.list", "{\"title\":\"t\"}"),
                actual(13L, "case.list", "{\"page\":3}"),
                actual(14L, "case.list", "{}"));

        ToolSelectionReport report = ToolSelectionJudge.evaluate(samples, actuals);

        assertEquals(5, report.total());
        assertEquals(4, report.toolExpected());
        assertEquals(2, report.toolMatched());
        assertEquals(1, report.argumentsMatched());
        assertEquals(1, report.silentExpected());
        assertEquals(0, report.silentHonored());
        assertEquals(4, report.misses().size());
        assertFalse(report.passed());
        assertEquals(0.5d, report.toolAccuracy(), 0.0001d);
        assertEquals(0.25d, report.argumentAccuracy(), 0.0001d);
        assertEquals(0.0d, report.silenceHonesty(), 0.0001d);
    }

    @Test
    void allCorrectGoldenRunPassesWithFullRates() {
        List<ToolSelectionGoldenSample> samples = List.of(
                sample(21L, "open defects", "apiAccess.catalog", "{\"kind\":\"defect\"}"),
                sample(22L, "just say hello", null, null));
        ToolSelectionReport report = ToolSelectionJudge.evaluate(samples, List.of(
                actual(21L, "apiAccess.catalog", "{\"kind\":\"defect\"}")));

        assertTrue(report.passed());
        assertEquals(1.0d, report.toolAccuracy(), 0.0001d);
        assertEquals(1.0d, report.argumentAccuracy(), 0.0001d);
        assertEquals(1.0d, report.silenceHonesty(), 0.0001d);
        assertTrue(report.misses().isEmpty());
    }

    @Test
    void anEmptyGoldenSetIsNotAPass() {
        ToolSelectionReport report = ToolSelectionJudge.evaluate(List.of(), List.of());
        assertEquals(0, report.total());
        assertFalse(report.passed());
    }
}
