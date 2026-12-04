package com.sixbean.testpike.aiservice.gen.domain.component;

import com.sixbean.testpike.aiservice.gen.api.dto.ScenarioKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behaviour of the case-level generation guard: one case per (requirement,
 * scenario kind), plus a near-duplicate refusal when a differently-kinded
 * candidate restates an existing case's subject.
 */
class CaseScenarioCoverageGuardTest {

    private static CaseScenarioCoverageGuard.ExistingCase existing(String caseNo, String title) {
        return new CaseScenarioCoverageGuard.ExistingCase(caseNo, title, "");
    }

    @Test
    void classifyCoversAllFiveKinds() {
        assertEquals(ScenarioKind.MAIN_FLOW,
                CaseScenarioCoverageGuard.classify("主营品牌新增页在数据权限为无时可保存品牌资料"));
        assertEquals(ScenarioKind.EQUIVALENCE,
                CaseScenarioCoverageGuard.classify("分别以运营与财务角色查询同一品牌列表结果一致"));
        assertEquals(ScenarioKind.COUNTER_EXAMPLE,
                CaseScenarioCoverageGuard.classify("品牌编码为空时保存被拒绝并提示编码必填"));
        assertEquals(ScenarioKind.BOUNDARY,
                CaseScenarioCoverageGuard.classify("品牌编码长度达到上限 20 位时保存成功"));
        assertEquals(ScenarioKind.STATE_COMBINATION,
                CaseScenarioCoverageGuard.classify("品牌处于停用状态时切换为启用后列表可见"));
    }

    @Test
    void classifyDefaultsToMainFlowOnUnmarkedText() {
        assertEquals(ScenarioKind.MAIN_FLOW,
                CaseScenarioCoverageGuard.classify("品牌资料保存后出现在列表首行"));
        assertEquals(ScenarioKind.MAIN_FLOW, CaseScenarioCoverageGuard.classify(""));
        assertEquals(ScenarioKind.MAIN_FLOW, CaseScenarioCoverageGuard.classify(null));
    }

    @Test
    void refusalOutranksBoundaryWhenBothShapesAppear() {
        assertEquals(ScenarioKind.COUNTER_EXAMPLE,
                CaseScenarioCoverageGuard.classify("品牌编码超过长度上限时被拒绝保存"));
    }

    @Test
    void sameKindAlreadyOnRecordBlocks() {
        List<CaseScenarioCoverageGuard.ExistingCase> existingCases = List.of(
                existing("TC-SYS-001", "主营品牌新增页在数据权限为无时可保存品牌资料"));

        CaseScenarioCoverageGuard.Verdict verdict = CaseScenarioCoverageGuard.evaluate(
                existingCases, "主营品牌新增页在数据权限为无时可保存品牌资料", 0.90);

        assertTrue(verdict.blocked());
        assertEquals(ScenarioKind.MAIN_FLOW, verdict.kind());
        assertEquals("TC-SYS-001", verdict.existingCaseNo());
    }

    @Test
    void differentKindUnderThresholdStaysClear() {
        List<CaseScenarioCoverageGuard.ExistingCase> existingCases = List.of(
                existing("TC-SYS-001", "品牌资料保存后出现在列表首行"));

        CaseScenarioCoverageGuard.Verdict verdict = CaseScenarioCoverageGuard.evaluate(
                existingCases, "品牌编码为空时保存被拒绝并提示编码必填", 0.90);

        assertFalse(verdict.blocked());
        assertEquals(ScenarioKind.COUNTER_EXAMPLE, verdict.kind());
        assertNull(verdict.existingCaseNo());
    }

    @Test
    void rewordedSameSubjectUnderAnotherKindBlocksOnSimilarity() {
        List<CaseScenarioCoverageGuard.ExistingCase> existingCases = List.of(
                existing("TC-SYS-011", "经营品牌列表按经营品牌名称查询时返回匹配的品牌记录行"));

        CaseScenarioCoverageGuard.Verdict verdict = CaseScenarioCoverageGuard.evaluate(
                existingCases, "不同经营品牌列表按经营品牌名称查询时返回匹配的品牌记录行", 0.90);

        assertTrue(verdict.blocked());
        assertEquals(ScenarioKind.EQUIVALENCE, verdict.kind());
        assertEquals("TC-SYS-011", verdict.existingCaseNo());
        assertTrue(verdict.score() >= 0.90);
    }

    @Test
    void thresholdTighteningReleasesTheNearDuplicate() {
        List<CaseScenarioCoverageGuard.ExistingCase> existingCases = List.of(
                existing("TC-SYS-011", "经营品牌列表按经营品牌名称查询时返回匹配的品牌记录行"));

        CaseScenarioCoverageGuard.Verdict verdict = CaseScenarioCoverageGuard.evaluate(
                existingCases, "不同经营品牌列表按经营品牌名称查询时返回匹配的品牌记录行", 1.0);

        assertFalse(verdict.blocked());
    }

    @Test
    void emptyRecordNeverBlocks() {
        CaseScenarioCoverageGuard.Verdict verdict = CaseScenarioCoverageGuard.evaluate(
                List.of(), "品牌资料保存后出现在列表首行", 0.90);

        assertFalse(verdict.blocked());
        assertNull(verdict.existingCaseNo());
    }

    @Test
    void thresholdReaderFallsBackToFactoryOutsideRange() {
        assertEquals(0.90, CaseScenarioCoverageGuard.threshold("0.90"));
        assertEquals(0.75, CaseScenarioCoverageGuard.threshold(" 0.75 "));
        assertEquals(0.90, CaseScenarioCoverageGuard.threshold("0.2"));
        assertEquals(0.90, CaseScenarioCoverageGuard.threshold("1.5"));
        assertEquals(0.90, CaseScenarioCoverageGuard.threshold("abc"));
        assertEquals(0.90, CaseScenarioCoverageGuard.threshold(null));
    }

    @Test
    void refusalMessageNamesTheExistingCase() {
        CaseScenarioCoverageGuard.Verdict verdict = CaseScenarioCoverageGuard.evaluate(
                List.of(existing("TC-SYS-007", "品牌资料保存后出现在列表首行")),
                "品牌资料保存后出现在列表首行", 0.90);

        String message = CaseScenarioCoverageGuard.refusalMessage(verdict);

        assertTrue(verdict.blocked());
        assertTrue(message.contains("TC-SYS-007"));
        assertFalse(message.isBlank());
    }
}
