package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 contract for the judge pre-review gate.
 *
 * <p>The gate routes an AI-generated case's judge signals into either the
 * normal review queue or the priority manual-review queue. It never approves
 * and never rejects: the human confirmation door is untouched by design.
 * Divergence detection covers three mechanical shapes — a rule-vs-LLM gap,
 * a rubric dimension spread and a borderline final score near the pass line.
 * All bands come from hot-updated config, none are hardcoded at the call
 * site.</p>
 */
class JudgePreReviewGateTest {

    private final JudgePreReviewGate gate = new JudgePreReviewGate();

    private static Map<String, Double> dims(double... scores) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (int i = 0; i < scores.length; i++) {
            out.put("dim" + (i + 1), scores[i]);
        }
        return out;
    }

    @Test
    void agreesOnQualityRoutesToNormalQueue() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 10, 5);
        JudgePreReviewOutcome outcome = gate.assess(82, dims(80, 84, 86), 83, params);
        assertEquals(JudgePreReviewRoute.NORMAL_ENQUEUE, outcome.route());
        assertTrue(outcome.divergenceReasons().isEmpty());
    }

    @Test
    void ruleAndLlmGapBeyondBandFlagsPriorityReview() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 10, 5);
        // rule says 90, llm mean says 70 -> gap 20 > band 10
        JudgePreReviewOutcome outcome = gate.assess(90, dims(70), 78, params);
        assertEquals(JudgePreReviewRoute.PRIORITY_MANUAL_REVIEW, outcome.route());
        assertTrue(outcome.divergenceReasons().contains(JudgePreReviewGate.REASON_RULE_LLM_GAP));
    }

    @Test
    void dimensionSpreadBeyondBandFlagsPriorityReview() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 10, 5);
        JudgePreReviewOutcome outcome = gate.assess(75, dims(60, 88, 74), 72, params);
        assertEquals(JudgePreReviewRoute.PRIORITY_MANUAL_REVIEW, outcome.route());
        assertTrue(outcome.divergenceReasons().contains(JudgePreReviewGate.REASON_DIMENSION_SPREAD));
    }

    @Test
    void singleDimensionNeverTriggersSpread() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 10, 5);
        JudgePreReviewOutcome outcome = gate.assess(null, dims(72), 72, params);
        assertFalse(outcome.divergenceReasons().contains(JudgePreReviewGate.REASON_DIMENSION_SPREAD));
    }

    @Test
    void borderlineFinalScoreFlagsPriorityReview() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 10, 5);
        // final 63, pass 60, margin 5 -> within borderline band
        JudgePreReviewOutcome outcome = gate.assess(64, dims(62, 65), 63, params);
        assertEquals(JudgePreReviewRoute.PRIORITY_MANUAL_REVIEW, outcome.route());
        assertTrue(outcome.divergenceReasons().contains(JudgePreReviewGate.REASON_BORDERLINE_SCORE));
    }

    @Test
    void missingSignalsFallBackToFinalScoreBorderlineOnly() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 10, 5);
        JudgePreReviewOutcome clear = gate.assess(null, null, 91, params);
        assertEquals(JudgePreReviewRoute.NORMAL_ENQUEUE, clear.route());
        JudgePreReviewOutcome edge = gate.assess(null, null, 58, params);
        assertEquals(JudgePreReviewRoute.PRIORITY_MANUAL_REVIEW, edge.route());
        assertEquals(1, edge.divergenceReasons().size());
        assertTrue(edge.divergenceReasons().contains(JudgePreReviewGate.REASON_BORDERLINE_SCORE));
    }

    @Test
    void zeroBandFlagsEvenAOnePointGap() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 0, 0);
        JudgePreReviewOutcome outcome = gate.assess(61, dims(60), 60, params);
        assertTrue(outcome.divergenceReasons().contains(JudgePreReviewGate.REASON_RULE_LLM_GAP));
        assertTrue(outcome.divergenceReasons().contains(JudgePreReviewGate.REASON_BORDERLINE_SCORE));
    }

    @Test
    void multipleDivergencesAreReportedTogether() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 3, 5);
        JudgePreReviewOutcome outcome = gate.assess(95, dims(30, 90), 61, params);
        assertEquals(3, outcome.divergenceReasons().size());
    }

    @Test
    void outOfRangeScoreIsRejectedNamingTheValue() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 10, 5);
        ValidationException ex = assertThrows(ValidationException.class,
                () -> gate.assess(120, dims(80), 84, params));
        assertTrue(ex.getMessage().contains("120"));
    }

    @Test
    void nullFinalScoreIsRejected() {
        JudgePreReviewParams params = new JudgePreReviewParams(60, 10, 5);
        assertThrows(ValidationException.class, () -> gate.assess(70, dims(70), null, params));
    }
}
