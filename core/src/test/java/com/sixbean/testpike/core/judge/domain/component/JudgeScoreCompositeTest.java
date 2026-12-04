package com.sixbean.testpike.core.judge.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * L2 contract for the shared score-composite component.
 *
 * <p>The behaviour must stay byte-identical to the arithmetic previously
 * private to the record service: rule score alone when no rubric scores
 * exist, rounded weighted rubric mean when only the model spoke, and the
 * snapshot-weighted blend otherwise (defaults 0.4 rule / 0.6 rubric when the
 * snapshot carries no weights, simple average when all dimension weights sum
 * to zero). Extracted as a single source so the intake pre-review can reuse
 * the same math without a second copy.</p>
 */
class JudgeScoreCompositeTest {

    private final JudgeScoreComposite composite = new JudgeScoreComposite();

    @Test
    void emptyOrMissingRubricScoresKeepTheRuleScore() {
        Map<String, Object> snapshot = Map.of("dimensions", List.of());
        assertEquals(80, composite.composite(snapshot, 80, Map.of()));
        assertEquals(80, composite.composite(snapshot, 80, null));
    }

    @Test
    void rubricOnlyScoresUseTheWeightedDimensionMean() {
        Map<String, Object> snapshot = Map.of("dimensions", List.of(
                Map.of("name", "accuracy", "weight", 3),
                Map.of("name", "clarity", "weight", 1)));
        assertEquals(75, composite.composite(snapshot, null,
                Map.of("accuracy", 70.0, "clarity", 90.0)));
    }

    @Test
    void blendHonoursSnapshotWeightsWhenPresent() {
        Map<String, Object> snapshot = Map.of(
                "wRule", 0.5, "wLlm", 0.5,
                "dimensions", List.of(Map.of("name", "accuracy", "weight", 1)));
        assertEquals(85, composite.composite(snapshot, 80, Map.of("accuracy", 90.0)));
    }

    @Test
    void blendFallsBackToDefaultWeightsWhenSnapshotCarriesNone() {
        Map<String, Object> snapshot = Map.of(
                "dimensions", List.of(Map.of("name", "accuracy", "weight", 1)));
        assertEquals(86, composite.composite(snapshot, 80, Map.of("accuracy", 90.0)));
    }

    @Test
    void zeroWeightTotalFallsBackToSimpleAverage() {
        Map<String, Object> snapshot = Map.of("dimensions", List.of(
                Map.of("name", "accuracy", "weight", 0),
                Map.of("name", "clarity", "weight", 0)));
        assertEquals(60, composite.composite(snapshot, null,
                Map.of("accuracy", 50.0, "clarity", 70.0)));
    }
}
