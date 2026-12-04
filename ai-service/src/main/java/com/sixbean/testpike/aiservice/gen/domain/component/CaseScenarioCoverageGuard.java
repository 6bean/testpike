package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.api.dto.ScenarioKind;
import com.sixbean.testpike.common.util.TitleIdempotentMerge;

import java.util.List;

/**
 * Generation-time guard over the cases a requirement already carries: a
 * requirement is supposed to end up with one case per scenario kind, so the
 * same kind arriving a second time is refused before any model call, and a
 * candidate that merely restates an existing case's subject under another
 * kind is refused on similarity. Both refusals name the existing case number
 * so the reader can go and look at it instead of regenerating blindly.
 * <p>The classifier is the only place the five {@link ScenarioKind} values are
 * mapped onto title wording; {@link ScenarioStrategy} keeps owning which kinds
 * a priority must cover. Reading a case list and the config rows stays with
 * the caller — this class is pure and touches no transport.
 */
public final class CaseScenarioCoverageGuard {

    /** K8 similarity cut for cross-kind restatements, allowed 0.5~1.0. */
    public static final String KEY_DEDUP_THRESHOLD = "ai.gen.case-dedup-threshold";

    /** Factory cut, same measured value the requirement merge ring shipped with. */
    public static final double FACTORY_THRESHOLD = 0.90;

    /** Refusal wording markers, most specific first: the first family that matches wins. */
    private static final List<String> COUNTER_EXAMPLE_MARKERS = List.of(
            "不合法", "非法", "无效", "被拒绝", "拒绝", "拦截", "不允许", "不支持", "报错", "失败", "越权"); // no-cjk-keep: zh title markers classified as counter-example

    private static final List<String> BOUNDARY_MARKERS = List.of(
            "边界", "上限", "下限", "最大值", "最小值", "最长", "最短", "恰好", "临界", "超长", "空值", "截断"); // no-cjk-keep: zh title markers classified as boundary

    private static final List<String> STATE_COMBINATION_MARKERS = List.of(
            "状态", "切换", "流转", "并发", "同时", "重复提交", "再次", "组合"); // no-cjk-keep: zh title markers classified as state combination

    private static final List<String> EQUIVALENCE_MARKERS = List.of(
            "等价", "同一", "不同", "分别", "另一", "其他", "一致"); // no-cjk-keep: zh title markers classified as equivalence

    private CaseScenarioCoverageGuard() {
    }

    /** One case already on record for the requirement (the fields the guard reads). */
    public record ExistingCase(String caseNo, String title, String expectedResult) {
    }

    /**
     * Outcome of one evaluation: {@code blocked} carries the colliding case
     * and the score that produced it; a clear verdict still reports the kind
     * the candidate was classified as.
     */
    public record Verdict(boolean blocked, ScenarioKind kind, String existingCaseNo,
                          String conflictingTitle, double score) {

        /** Clear verdict: nothing on record for this kind, no close restatement. */
        public static Verdict clear(ScenarioKind kind) {
            return new Verdict(false, kind, null, null, 0.0);
        }

        /** Refusal verdict pointing at the case that already carries this subject. */
        public static Verdict refuse(ScenarioKind kind, ExistingCase colliding, double score) {
            return new Verdict(true, kind, colliding.caseNo(), colliding.title(), score);
        }
    }

    /**
     * Kind of a case title by its wording (the single mapping source). The
     * families are checked most-specific-first so a sentence that carries both
     * a refusal and a boundary word is read as the refusal it asserts;
     * unmarked wording is the main flow, which is where most cases live.
     */
    public static ScenarioKind classify(String text) {
        if (text == null || text.isBlank()) {
            return ScenarioKind.MAIN_FLOW;
        }
        if (containsAny(text, COUNTER_EXAMPLE_MARKERS)) {
            return ScenarioKind.COUNTER_EXAMPLE;
        }
        if (containsAny(text, BOUNDARY_MARKERS)) {
            return ScenarioKind.BOUNDARY;
        }
        if (containsAny(text, STATE_COMBINATION_MARKERS)) {
            return ScenarioKind.STATE_COMBINATION;
        }
        if (containsAny(text, EQUIVALENCE_MARKERS)) {
            return ScenarioKind.EQUIVALENCE;
        }
        return ScenarioKind.MAIN_FLOW;
    }

    /**
     * Evaluates one candidate against the cases the requirement already has.
     * A case of the same kind blocks outright (one case per kind); otherwise
     * the strongest same-subject score decides against {@code threshold}.
     */
    public static Verdict evaluate(List<ExistingCase> existing, String candidateText, double threshold) {
        ScenarioKind kind = classify(candidateText);
        ExistingCase sameKind = null;
        double sameKindScore = -1.0;
        ExistingCase nearest = null;
        double nearestScore = 0.0;
        for (ExistingCase onRecord : existing == null ? List.<ExistingCase>of() : existing) {
            double score = TitleIdempotentMerge.sameRuleScore(
                    onRecord.title(), onRecord.expectedResult(), candidateText, "");
            if (classify(onRecord.title()) == kind && score > sameKindScore) {
                sameKind = onRecord;
                sameKindScore = Math.max(score, 0.0);
            }
            if (score > nearestScore) {
                nearest = onRecord;
                nearestScore = score;
            }
        }
        if (sameKind != null) {
            return Verdict.refuse(kind, sameKind, Math.max(sameKindScore, 0.0));
        }
        if (nearest != null && nearestScore >= threshold) {
            return Verdict.refuse(kind, nearest, nearestScore);
        }
        return Verdict.clear(kind);
    }

    /** Similarity cut from a raw config row; bad rows fall back to the factory cut. */
    public static double threshold(String rawThreshold) {
        return TitleIdempotentMerge.parseThreshold(rawThreshold, FACTORY_THRESHOLD);
    }

    /**
     * Reader-facing refusal: what was found, where to look, and what to do
     * instead — the three parts every refusal on this path carries.
     */
    public static String refusalMessage(Verdict verdict) {
        return "该需求点已有同类用例 " + verdict.existingCaseNo()
                + "（" + truncate(verdict.conflictingTitle(), 40) + "），本次未重复生成；" // no-cjk-keep: zh refusal sentence shown to the operator
                + "如需补充其他场景，请在用例评审中打开该用例确认后按场景补充"; // no-cjk-keep: zh refusal sentence shown to the operator
    }

    private static boolean containsAny(String text, List<String> markers) {
        for (String marker : markers) {
            if (text.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static String truncate(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength) + "…"; // no-cjk-keep: zh ellipsis in the truncated title
    }
}
