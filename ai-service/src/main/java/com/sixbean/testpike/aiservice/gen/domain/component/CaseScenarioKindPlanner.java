package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.api.dto.ScenarioKind;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Picks the scenario kind the next generation run should target for one
 * requirement: a requirement is meant to end up with three to five cases that
 * differ by scenario kind, so a run that finds the first kinds already on
 * record aims at the next uncovered one instead of producing another variant
 * of what is there.
 * <p>The five kinds and their reading come from {@link ScenarioKind} and
 * {@link CaseScenarioCoverageGuard#classify(String)} — this class owns neither,
 * it only counts what a requirement already covers and names what is missing.
 * Reading the case list stays with the caller: the planner is pure.
 */
public final class CaseScenarioKindPlanner {

    /** Lower bound of the case count a requirement should reach. */
    public static final int CASE_MIN = 3;

    /** Upper bound of the case count a requirement should reach. */
    public static final int CASE_MAX = 5;

    /** Per-kind wording: what the targeted run has to prove, keyed by kind. */
    private static final Map<ScenarioKind, String> KIND_GUIDANCE = new EnumMap<>(ScenarioKind.class);

    static {
        KIND_GUIDANCE.put(ScenarioKind.MAIN_FLOW,
                "正常输入下走通主路径，断言最终可见的业务结果"); // no-cjk-keep: zh prompt guidance for the targeted scenario kind
        KIND_GUIDANCE.put(ScenarioKind.EQUIVALENCE,
                "同义输入或等价数据得到同一结果，断言两类输入的结果一致"); // no-cjk-keep: zh prompt guidance for the targeted scenario kind
        KIND_GUIDANCE.put(ScenarioKind.COUNTER_EXAMPLE,
                "非法输入或不满足前置条件时被拒绝，断言拒绝原因可见"); // no-cjk-keep: zh prompt guidance for the targeted scenario kind
        KIND_GUIDANCE.put(ScenarioKind.BOUNDARY,
                "取边界值（空值、上下限、恰好临界）时行为确定，断言边界内外结果不同"); // no-cjk-keep: zh prompt guidance for the targeted scenario kind
        KIND_GUIDANCE.put(ScenarioKind.STATE_COMBINATION,
                "状态切换或重复提交时保持一致，断言状态与副作用不重复"); // no-cjk-keep: zh prompt guidance for the targeted scenario kind
    }

    private static final Map<ScenarioKind, String> KIND_LABEL = new EnumMap<>(ScenarioKind.class);

    static {
        KIND_LABEL.put(ScenarioKind.MAIN_FLOW, "主流程"); // no-cjk-keep: zh scenario kind label used in the prompt segment
        KIND_LABEL.put(ScenarioKind.EQUIVALENCE, "等价类"); // no-cjk-keep: zh scenario kind label used in the prompt segment
        KIND_LABEL.put(ScenarioKind.COUNTER_EXAMPLE, "反例"); // no-cjk-keep: zh scenario kind label used in the prompt segment
        KIND_LABEL.put(ScenarioKind.BOUNDARY, "边界"); // no-cjk-keep: zh scenario kind label used in the prompt segment
        KIND_LABEL.put(ScenarioKind.STATE_COMBINATION, "状态组合"); // no-cjk-keep: zh scenario kind label used in the prompt segment
    }

    private CaseScenarioKindPlanner() {
    }

    /**
     * Outcome of one planning pass: the kind the run should target (null when
     * every kind is already on record), how many distinct kinds the
     * requirement covers today, and the prompt segment that states the target
     * (empty when there is nothing to aim at).
     */
    public record Plan(ScenarioKind target, int coveredKinds, String directive) {

        /** Nothing left to aim at: every kind is on record. */
        public static Plan complete(int coveredKinds) {
            return new Plan(null, coveredKinds, "");
        }

        public boolean targeted() {
            return target != null;
        }
    }

    /**
     * Plans the next run: counts the kinds the requirement already covers
     * (titles are the only input, same reading the guard uses) and targets the
     * first kind of the canonical {@link ScenarioKind} order that is missing —
     * the order is the reading order of a case list, not a priority.
     */
    public static Plan plan(List<CaseScenarioCoverageGuard.ExistingCase> existing) {
        Set<ScenarioKind> covered = new LinkedHashSet<>();
        for (CaseScenarioCoverageGuard.ExistingCase onRecord : existing == null
                ? List.<CaseScenarioCoverageGuard.ExistingCase>of() : existing) {
            covered.add(CaseScenarioCoverageGuard.classify(onRecord.title()));
        }
        for (ScenarioKind kind : ScenarioKind.values()) {
            if (!covered.contains(kind)) {
                return new Plan(kind, covered.size(), directive(kind, covered.size()));
            }
        }
        return Plan.complete(covered.size());
    }

    /**
     * Prompt segment stating the target kind. The count band, the parameter
     * set for role/permission/data scope, and the step/assertion bounds travel
     * together so a single generation run never grows back into the coarse
     * many-target shape this band exists to prevent.
     */
    public static String directive(ScenarioKind kind, int coveredKinds) {
        String label = KIND_LABEL.getOrDefault(kind, kind.code());
        String guidance = KIND_GUIDANCE.getOrDefault(kind, "");
        return "【本次场景型】本次只生成「" + label + "」（" + kind.code() + "）场景的用例：" + guidance // no-cjk-keep: zh prompt segment stated to the model
                + "。同一需求点按主流程、等价类、反例、边界、状态组合五型合计产出 " + CASE_MIN // no-cjk-keep: zh prompt segment stated to the model
                + "-" + CASE_MAX + " 条，当前已覆盖 " + coveredKinds + " 型；角色、权限、数据范围" // no-cjk-keep: zh prompt segment stated to the model
                + "用参数集表达，不按组合逐条生成；单条用例步骤 4-12 条、判定目标 1-2 个，超出即拆场景。"; // no-cjk-keep: zh prompt segment stated to the model
    }

    /** Human label of a kind (same source the prompt segment uses). */
    public static String label(ScenarioKind kind) {
        return kind == null ? "" : KIND_LABEL.getOrDefault(kind, kind.code());
    }
}
