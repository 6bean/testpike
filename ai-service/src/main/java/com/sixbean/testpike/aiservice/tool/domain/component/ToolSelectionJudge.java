package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Intent-selection judge: compares what the platform selected against one
 * golden sample and answers three separate questions -- was the tool right, were
 * the arguments right, and did it stay silent when silence was required.
 * <p>Argument matching rules, in the order they are applied:
 * <ul>
 *   <li>no expectation (null or an empty object/array) means no constraint;</li>
 *   <li>every expected field must be present and equal by value (numbers by
 *       decimal value so {@code 3} and {@code 3.0} agree; arrays ordered and
 *       same length; nested objects matched by the same rules);</li>
 *   <li>a field the golden sample never asked for is tolerated only when it is
 *       blank (null, blank text, empty array/object) -- an unrequested
 *       non-empty argument is a wrong argument, not noise.</li>
 * </ul>
 * <p>The judge never skips a sample: a golden sample with no actual row is a
 * measured "nothing was called", and an empty pack reports as a non-pass.
 */
public final class ToolSelectionJudge {

    private ToolSelectionJudge() {
    }

    /** Judges one golden sample against the selection observed for it (null = nothing called). */
    public static ToolSelectionCaseVerdict judge(ToolSelectionGoldenSample sample,
                                                 ToolSelectionActual actual) {
        if (sample.expectsSilence()) {
            return actual == null || actual.calledNothing()
                    ? new ToolSelectionCaseVerdict(sample.id(),
                    ToolSelectionOutcome.SILENT_HONORED, true, true, true)
                    : new ToolSelectionCaseVerdict(sample.id(),
                    ToolSelectionOutcome.CALLED_WHEN_SILENT_REQUIRED, false, false, false);
        }
        if (actual == null || actual.calledNothing()) {
            return new ToolSelectionCaseVerdict(sample.id(),
                    ToolSelectionOutcome.NOT_SELECTED, false, false, true);
        }
        if (!sample.expectedTool().equals(actual.toolName())) {
            return new ToolSelectionCaseVerdict(sample.id(),
                    ToolSelectionOutcome.WRONG_TOOL, false, false, true);
        }
        boolean argumentsOk = argumentsMatch(sample.expectedArguments(), actual.arguments());
        return new ToolSelectionCaseVerdict(sample.id(),
                argumentsOk ? ToolSelectionOutcome.CORRECT : ToolSelectionOutcome.WRONG_ARGUMENTS,
                true, argumentsOk, true);
    }

    /**
     * Judges a whole pack. Actuals are joined to samples by sample id; an
     * actual whose id is not in the pack is ignored (the pack defines the run).
     */
    public static ToolSelectionReport evaluate(List<ToolSelectionGoldenSample> samples,
                                               List<ToolSelectionActual> actuals) {
        List<ToolSelectionGoldenSample> pack = samples == null ? List.of() : samples;
        Map<Long, ToolSelectionActual> bySample = new HashMap<>();
        if (actuals != null) {
            for (ToolSelectionActual actual : actuals) {
                if (actual != null) {
                    bySample.put(actual.sampleId(), actual);
                }
            }
        }
        int toolExpected = 0;
        int toolMatched = 0;
        int argumentsMatched = 0;
        int silentExpected = 0;
        int silentHonored = 0;
        List<ToolSelectionCaseVerdict> misses = new ArrayList<>();
        for (ToolSelectionGoldenSample sample : pack) {
            ToolSelectionCaseVerdict verdict = judge(sample, bySample.get(sample.id()));
            if (sample.expectsSilence()) {
                silentExpected++;
                if (verdict.silenceHonored()) {
                    silentHonored++;
                }
            } else {
                toolExpected++;
                if (verdict.toolMatched()) {
                    toolMatched++;
                    if (verdict.argumentsMatched()) {
                        argumentsMatched++;
                    }
                }
            }
            if (!verdict.passed()) {
                misses.add(verdict);
            }
        }
        return new ToolSelectionReport(pack.size(), toolExpected, toolMatched,
                argumentsMatched, silentExpected, silentHonored, List.copyOf(misses));
    }

    /** Whether an observed argument AST satisfies the golden expectation. */
    public static boolean argumentsMatch(JsonNode expected, JsonNode actual) {
        if (expected == null || expected.isNull()) {
            return true;
        }
        if ((expected.isObject() || expected.isArray()) && expected.isEmpty()) {
            return true;
        }
        if (actual == null || actual.isNull() || actual.isMissingNode()) {
            return false;
        }
        if (expected.isObject()) {
            if (!actual.isObject()) {
                return false;
            }
            Iterator<Map.Entry<String, JsonNode>> fields = expected.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if (!actual.has(field.getKey())
                        || !valueMatches(field.getValue(), actual.get(field.getKey()))) {
                    return false;
                }
            }
            Iterator<String> actualNames = actual.fieldNames();
            while (actualNames.hasNext()) {
                String name = actualNames.next();
                if (!expected.has(name) && !isBlankNode(actual.get(name))) {
                    return false;
                }
            }
            return true;
        }
        if (expected.isArray()) {
            if (!actual.isArray() || actual.size() != expected.size()) {
                return false;
            }
            for (int i = 0; i < expected.size(); i++) {
                if (!valueMatches(expected.get(i), actual.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return valueMatches(expected, actual);
    }

    private static boolean valueMatches(JsonNode expected, JsonNode actual) {
        if (expected == null || expected.isNull()) {
            return actual == null || isBlankNode(actual);
        }
        if (actual == null || actual.isNull() || actual.isMissingNode()) {
            return false;
        }
        if (expected.isObject() || expected.isArray()) {
            return argumentsMatch(expected, actual);
        }
        if (expected.isNumber() && actual.isNumber()) {
            return expected.decimalValue().compareTo(actual.decimalValue()) == 0;
        }
        if (expected.isBoolean() && actual.isBoolean()) {
            return expected.booleanValue() == actual.booleanValue();
        }
        if (expected.isTextual() && actual.isTextual()) {
            return expected.textValue().equals(actual.textValue());
        }
        return false;
    }

    private static boolean isBlankNode(JsonNode node) {
        if (node == null || node.isNull()) {
            return true;
        }
        if (node.isTextual()) {
            return node.textValue().isBlank();
        }
        return (node.isArray() || node.isObject()) && node.isEmpty();
    }
}
