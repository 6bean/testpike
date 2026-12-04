package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Judge pre-review divergence detector for AI-generated cases (pure L2 unit).
 *
 * <p>Before a generated case reaches the review queue, the platform already
 * holds the judge signals produced by the rubric run: the deterministic rule
 * score, the per-dimension LLM scores and the weighted final score. This gate
 * reads those signals and decides only one thing — whether the signals agree.
 * Agreement means the case can wait in the normal queue; any divergence means
 * a human should look at it first.</p>
 *
 * <p>Three mechanical shapes count as divergence:</p>
 * <ul>
 *   <li>{@code RULE_LLM_GAP} — the deterministic rule verdict and the average
 *       rubric score disagree by more than the consensus band;</li>
 *   <li>{@code DIMENSION_SPREAD} — the rubric dimensions themselves disagree
 *       by more than the consensus band (max minus min, two or more
 *       dimensions only);</li>
 *   <li>{@code BORDERLINE_SCORE} — the final score sits within the boundary
 *       margin of the pass line, where tiny noise flips pass/fail.</li>
 * </ul>
 *
 * <p>Bands arrive through {@link JudgePreReviewConfig} (hot-updated keys,
 * nothing hardcoded at the call site). The gate never approves, never
 * rejects and never burns a model call — the human confirmation door and the
 * write path stay exactly where they are.</p>
 */
@Component
public class JudgePreReviewGate {

    public static final String REASON_RULE_LLM_GAP = "RULE_LLM_GAP";
    public static final String REASON_DIMENSION_SPREAD = "DIMENSION_SPREAD";
    public static final String REASON_BORDERLINE_SCORE = "BORDERLINE_SCORE";

    /**
     * @param ruleScore   deterministic rule-engine score (nullable when the
     *                    rule check did not run)
     * @param llmScores   per-dimension rubric scores (nullable/empty when no
     *                    LLM rubric run exists)
     * @param finalScore  the weighted composite score; required
     * @param params      hot-updated bands from {@link JudgePreReviewConfig}
     */
    public JudgePreReviewOutcome assess(Integer ruleScore, Map<String, Double> llmScores,
                                        Integer finalScore, JudgePreReviewParams params) {
        if (finalScore == null) {
            throw new ValidationException("预审缺少裁判合成分（finalScore 为空）——"
                    + "请携带该样本最近一次裁判运行的合成分再调用预审判据")  // no-cjk-keep: user-facing message
                    .withMessageKey("judge.prereview.final_score_required");
        }
        requireRange("合成分", finalScore);
        requireRange("规则分", ruleScore);
        List<String> reasons = new ArrayList<>();
        boolean hasLlm = llmScores != null && !llmScores.isEmpty();
        if (ruleScore != null && hasLlm) {
            double mean = llmScores.values().stream().mapToDouble(Double::doubleValue).average().orElse(0);
            if (Math.abs(ruleScore - mean) > params.consensusBand()) {
                reasons.add(REASON_RULE_LLM_GAP);
            }
        }
        if (hasLlm && llmScores.size() >= 2) {
            double max = llmScores.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
            double min = llmScores.values().stream().mapToDouble(Double::doubleValue).min().orElse(0);
            if (max - min > params.consensusBand()) {
                reasons.add(REASON_DIMENSION_SPREAD);
            }
        }
        if (Math.abs(finalScore - params.passThreshold()) <= params.boundaryMargin()) {
            reasons.add(REASON_BORDERLINE_SCORE);
        }
        JudgePreReviewRoute route = reasons.isEmpty()
                ? JudgePreReviewRoute.NORMAL_ENQUEUE
                : JudgePreReviewRoute.PRIORITY_MANUAL_REVIEW;
        return new JudgePreReviewOutcome(route, List.copyOf(reasons));
    }

    private void requireRange(String label, Integer score) {
        if (score != null && (score < 0 || score > 100)) {
            throw new ValidationException(label + "须在 0~100 之间（收到 " + score
                    + "）——越界分数说明上游取数有误，先核对裁判流水再预审")  // no-cjk-keep: user-facing message
                    .withMessageKey("judge.prereview.score_out_of_range", label, score);
        }
    }
}
