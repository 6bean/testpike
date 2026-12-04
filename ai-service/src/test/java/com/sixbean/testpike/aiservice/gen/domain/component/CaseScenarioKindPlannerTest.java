package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.api.dto.ScenarioKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Band over the scenario kind a generation run aims at: an empty requirement
 * targets the main flow, a requirement already carrying kinds aims at the
 * first missing one in the canonical order, and a requirement carrying all
 * five gets no target and no prompt segment.
 */
class CaseScenarioKindPlannerTest {

    private static CaseScenarioCoverageGuard.ExistingCase onRecord(String caseNo, String title) {
        return new CaseScenarioCoverageGuard.ExistingCase(caseNo, title, "");
    }

    private static List<CaseScenarioCoverageGuard.ExistingCase> covering(ScenarioKind... kinds) {
        List<CaseScenarioCoverageGuard.ExistingCase> rows = new ArrayList<>();
        for (ScenarioKind kind : kinds) {
            rows.add(onRecord("TC-" + rows.size(), titleOf(kind)));
        }
        return rows;
    }

    /** One title per kind that the shared classifier reads as that kind. */
    private static String titleOf(ScenarioKind kind) {
        return switch (kind) {
            case MAIN_FLOW -> "提交合法工单后列表可见";
            case EQUIVALENCE -> "同义输入分别提交得到一致结果"; // no-cjk-keep: zh test fixture title read by the shared classifier
            case COUNTER_EXAMPLE -> "非法参数提交被拒绝并给出原因"; // no-cjk-keep: zh test fixture title read by the shared classifier
            case BOUNDARY -> "名称长度取上限值与超长值的行为"; // no-cjk-keep: zh test fixture title read by the shared classifier
            case STATE_COMBINATION -> "重复提交时状态一致且不产生副作用"; // no-cjk-keep: zh test fixture title read by the shared classifier
        };
    }

    @Test
    void emptyRequirementTargetsMainFlow() {
        CaseScenarioKindPlanner.Plan plan = CaseScenarioKindPlanner.plan(List.of());

        assertThat(plan.targeted()).isTrue();
        assertThat(plan.target()).isEqualTo(ScenarioKind.MAIN_FLOW);
        assertThat(plan.coveredKinds()).isZero();
        assertThat(plan.directive()).contains("main-flow");
    }

    @Test
    void firstMissingKindInCanonicalOrderIsTargeted() {
        CaseScenarioKindPlanner.Plan plan = CaseScenarioKindPlanner.plan(covering(ScenarioKind.MAIN_FLOW));

        assertThat(plan.target()).isEqualTo(ScenarioKind.EQUIVALENCE);
        assertThat(plan.coveredKinds()).isEqualTo(1);
        assertThat(plan.directive()).contains("equivalence");
    }

    @Test
    void coveredKindsAreNotSkippedOverWhenGapSitsInTheMiddle() {
        CaseScenarioKindPlanner.Plan plan = CaseScenarioKindPlanner.plan(
                covering(ScenarioKind.MAIN_FLOW, ScenarioKind.COUNTER_EXAMPLE));

        assertThat(plan.target()).isEqualTo(ScenarioKind.EQUIVALENCE);
        assertThat(plan.coveredKinds()).isEqualTo(2);
    }

    @Test
    void allFiveKindsCoveredYieldsNoTargetAndNoDirective() {
        CaseScenarioKindPlanner.Plan plan = CaseScenarioKindPlanner.plan(covering(ScenarioKind.values()));

        assertThat(plan.targeted()).isFalse();
        assertThat(plan.target()).isNull();
        assertThat(plan.coveredKinds()).isEqualTo(5);
        assertThat(plan.directive()).isEmpty();
    }

    @Test
    void repeatedKindCountsOnce() {
        CaseScenarioKindPlanner.Plan plan = CaseScenarioKindPlanner.plan(covering(
                ScenarioKind.MAIN_FLOW, ScenarioKind.MAIN_FLOW, ScenarioKind.MAIN_FLOW));

        assertThat(plan.coveredKinds()).isEqualTo(1);
        assertThat(plan.target()).isEqualTo(ScenarioKind.EQUIVALENCE);
    }

    @Test
    void nullCaseListIsReadAsAnEmptyRequirement() {
        CaseScenarioKindPlanner.Plan plan = CaseScenarioKindPlanner.plan(null);

        assertThat(plan.target()).isEqualTo(ScenarioKind.MAIN_FLOW);
        assertThat(plan.directive()).contains("main-flow");
    }

    @Test
    void directiveCarriesTheCountBandAndTheParameterSetRule() {
        String directive = CaseScenarioKindPlanner.directive(ScenarioKind.BOUNDARY, 2);

        assertThat(directive).contains("3-5");
        assertThat(directive).contains("参数集");
        assertThat(directive).contains("4-12");
        assertThat(directive).contains("已覆盖 2 型");
    }

    @Test
    void everyKindHasItsOwnGuidanceAndLabel() {
        for (ScenarioKind kind : ScenarioKind.values()) {
            String directive = CaseScenarioKindPlanner.directive(kind, 0);

            assertThat(CaseScenarioKindPlanner.label(kind)).isNotEmpty();
            assertThat(directive).contains(kind.code());
            assertThat(directive).contains(CaseScenarioKindPlanner.label(kind));
        }
        assertThat(CaseScenarioKindPlanner.directive(ScenarioKind.BOUNDARY, 0))
                .isNotEqualTo(CaseScenarioKindPlanner.directive(ScenarioKind.MAIN_FLOW, 0));
    }
}
