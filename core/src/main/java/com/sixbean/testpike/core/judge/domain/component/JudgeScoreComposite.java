package com.sixbean.testpike.core.judge.domain.component;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Single source for the judge score-composite arithmetic.
 *
 * <p>The record service and the intake pre-review both fold a deterministic
 * rule score and per-dimension rubric scores into one final score. Keeping
 * the math in one component prevents the two call sites from drifting apart.
 * Semantics are exactly what the record service carried privately: rubric
 * scores alone round through the dimension-weighted mean, a rule score with
 * no rubric scores passes through, otherwise the blend uses the snapshot's
 * wRule/wLlm weights (defaults 0.4/0.6) and the weighted mean degrades to a
 * simple average when all dimension weights total zero.</p>
 */
@Component
public class JudgeScoreComposite {

    public int composite(Map<String, Object> snapshot, Integer ruleScore,
                         Map<String, Double> llmScores) {
        if (llmScores == null || llmScores.isEmpty()) {
            return ruleScore;
        }
        double llmWeighted = weightedDimensionMean(snapshot, llmScores);
        if (ruleScore == null) {
            return (int) Math.round(llmWeighted);
        }
        double wRule = numberOr(snapshot.get("wRule"), 0.4);
        double wLlm = numberOr(snapshot.get("wLlm"), 0.6);
        return (int) Math.round(ruleScore * wRule + llmWeighted * wLlm);
    }

    public double weightedDimensionMean(Map<String, Object> snapshot, Map<String, Double> llmScores) {
        Map<String, Double> weights = dimensionWeights(snapshot);
        double sum = 0;
        double weightTotal = 0;
        for (Map.Entry<String, Double> e : llmScores.entrySet()) {
            double w = weights.getOrDefault(e.getKey(), 1.0);
            sum += e.getValue() * w;
            weightTotal += w;
        }
        if (weightTotal <= 0) {
            return llmScores.values().stream().mapToDouble(Double::doubleValue).average().orElse(0);
        }
        return sum / weightTotal;
    }

    public Map<String, Double> dimensionWeights(Map<String, Object> snapshot) {
        Map<String, Double> out = new HashMap<>();
        Object raw = snapshot.get("dimensions");
        if (!(raw instanceof List<?> list)) {
            return out;
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> m && m.get("name") != null && m.get("weight") != null) {
                out.put(String.valueOf(m.get("name")), numberOr(m.get("weight"), 0));
            }
        }
        return out;
    }

    public double numberOr(Object value, double fallback) {
        return value instanceof Number n ? n.doubleValue() : fallback;
    }
}
