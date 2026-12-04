package com.sixbean.testpike.aiservice.tool.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.sixbean.testpike.aiservice.goldenreplay.domain.component.OutputDriftDigest;
import com.sixbean.testpike.aiservice.judge.infrastructure.remote.JudgeSampleBrief;
import com.sixbean.testpike.common.exception.ValidationException;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Runs the intent-selection golden pack through two sides and measures it
 * twice: per-sample drift digests (the shared ledger digest shape from
 * {@link OutputDriftDigest}, so the core drift ledger re-derives the rate as it
 * does for every axis) and two judged reports via {@link ToolSelectionJudge}
 * (the one judge of this domain — a replay never judges by a second rule set).
 *
 * <p>Canonical selection form: the selected tool name plus the argument AST
 * with object keys sorted, numbers compared by value ({@code 3} equals
 * {@code 3.0}) and arrays kept in order. Formatting differences therefore
 * never read as drift, while a changed tool or a changed argument value always
 * does. A side that calls nothing canonicalizes to the empty string, which is
 * how silence is carried into the comparison.
 *
 * <p>An empty pack is refused: a replay with no samples would drift at 0% and
 * read as a pass while measuring nothing.
 */
public final class ToolSelectionReplay {

    private ToolSelectionReplay() {
    }

    /** Replays one pack through both sides and joins the two measurements. */
    public static ToolSelectionReplayOutcome run(
            List<ToolSelectionGoldenSample> samples,
            Function<ToolSelectionGoldenSample, ToolSelectionActual> controlSide,
            Function<ToolSelectionGoldenSample, ToolSelectionActual> candidateSide) {
        if (samples == null || samples.isEmpty()) {
            throw new ValidationException("the intent-selection golden pack carries zero samples, so a replay"
                    + " would measure nothing. Add samples to the pack in the eval management page, then replay.");
        }
        if (controlSide == null || candidateSide == null) {
            throw new ValidationException("an intent-selection replay needs both a control and a candidate side");
        }
        List<ToolSelectionActual> controlActuals = new ArrayList<>(samples.size());
        List<ToolSelectionActual> candidateActuals = new ArrayList<>(samples.size());
        List<ToolSelectionPair> pairs = new ArrayList<>(samples.size());
        int drifted = 0;
        for (ToolSelectionGoldenSample sample : samples) {
            ToolSelectionActual control = controlSide.apply(sample);
            ToolSelectionActual candidate = candidateSide.apply(sample);
            controlActuals.add(control == null
                    ? new ToolSelectionActual(sample.id(), "", null) : control);
            candidateActuals.add(candidate == null
                    ? new ToolSelectionActual(sample.id(), "", null) : candidate);
            String controlDigest = OutputDriftDigest.digestOf(canonicalSelection(control));
            String candidateDigest = OutputDriftDigest.digestOf(canonicalSelection(candidate));
            if (!controlDigest.equals(candidateDigest)) {
                drifted++;
            }
            pairs.add(new ToolSelectionPair(String.valueOf(sample.id()), controlDigest, candidateDigest));
        }
        ToolSelectionReport controlReport = ToolSelectionJudge.evaluate(samples, controlActuals);
        ToolSelectionReport candidateReport = ToolSelectionJudge.evaluate(samples, candidateActuals);
        return new ToolSelectionReplayOutcome(OutputDriftDigest.packDigest(packBriefs(samples)),
                controlReport, candidateReport, List.copyOf(pairs), samples.size(), drifted);
    }

    /** Normalized selection text: tool name plus canonical arguments ("" when nothing was called). */
    static String canonicalSelection(ToolSelectionActual actual) {
        if (actual == null || actual.calledNothing()) {
            return "";
        }
        return actual.toolName().trim() + "\n" + canonicalNode(actual.arguments());
    }

    /**
     * Canonical AST text: object keys sorted (field order is noise), arrays in
     * order, numbers by decimal value, text quoted. The output is stable across
     * two sides reading the same content in a different field order.
     */
    static String canonicalNode(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (node.isObject()) {
            Map<String, JsonNode> sorted = new TreeMap<>();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                sorted.put(field.getKey(), field.getValue());
            }
            StringBuilder text = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<String, JsonNode> field : sorted.entrySet()) {
                if (!first) {
                    text.append(',');
                }
                first = false;
                text.append(quote(field.getKey())).append(':').append(canonicalNode(field.getValue()));
            }
            return text.append('}').toString();
        }
        if (node.isArray()) {
            StringBuilder text = new StringBuilder("[");
            for (int i = 0; i < node.size(); i++) {
                if (i > 0) {
                    text.append(',');
                }
                text.append(canonicalNode(node.get(i)));
            }
            return text.append(']').toString();
        }
        if (node.isNumber()) {
            return node.decimalValue().stripTrailingZeros().toPlainString();
        }
        if (node.isBoolean()) {
            return Boolean.toString(node.booleanValue());
        }
        return quote(node.asText(""));
    }

    private static String quote(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /** Pack snapshot as the shared digest input: utterance in, expected selection out. */
    private static List<JudgeSampleBrief> packBriefs(List<ToolSelectionGoldenSample> samples) {
        List<JudgeSampleBrief> briefs = new ArrayList<>(samples.size());
        for (ToolSelectionGoldenSample sample : samples) {
            ToolSelectionActual expected = new ToolSelectionActual(sample.id(),
                    sample.expectedTool(), sample.expectedArguments());
            briefs.add(new JudgeSampleBrief(sample.id(), sample.utterance(),
                    canonicalSelection(expected), List.of(), 0));
        }
        return briefs;
    }
}
