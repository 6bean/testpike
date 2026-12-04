package com.sixbean.testpike.aiservice.llm.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


class LlmPromptAssemblerTest {

    private final TokenCounter counter = new TokenCounter();
    private final LlmPromptAssembler assembler = new LlmPromptAssembler(counter);

    
    private static final String BODY_A = "The API timeout threshold must be 30 seconds for every endpoint.";
    private static final String BODY_B = "Login test cases must include a captcha verification step.";

    private static SkillInjectionItem item(long id, int role, int priority, int enabled,
                                           String name, String body) {
        return new SkillInjectionItem(id, 2, role, priority, enabled, name, body);
    }

    
    @Test
    void roleOneScriptSkillEntersStageTwoOnly() {
        List<SkillInjectionItem> items = List.of(item(11, 1, 0, 1, "script-spec", BODY_A));
        assertTrue(assembler.assemble(SkillStage.SCRIPT_GEN, 100_000, items).segment().contains("script-spec"),
                "stage2 must contain the role=1 skill");
        assertFalse(assembler.assemble(SkillStage.CASE_GEN, 100_000, items).segment().contains("script-spec"),
                "stage1 must not contain the role=1 skill");
        assertFalse(assembler.assemble(SkillStage.F2_EXTRACT, 100_000, items).usageTraces().size() == 1,
                "F2 must not produce a role=1 usage trace");
        assertFalse(assembler.assemble(SkillStage.REPAIR_LOOP, 100_000, items).segment().contains("script-spec"),
                "repair loop must not contain the role=1 skill");
    }

    
    @Test
    void roleTwoTestSkillEntersRepairLoopOnly() {
        List<SkillInjectionItem> items = List.of(item(22, 2, 0, 1, "exec-verdict", BODY_A));
        assertTrue(assembler.assemble(SkillStage.REPAIR_LOOP, 100_000, items).segment().contains("exec-verdict"));
        assertFalse(assembler.assemble(SkillStage.CASE_GEN, 100_000, items).segment().contains("exec-verdict"));
        assertFalse(assembler.assemble(SkillStage.SCRIPT_GEN, 100_000, items).segment().contains("exec-verdict"));
    }

    
    @Test
    void roleThreeGeneralSkillEntersEveryStage() {
        List<SkillInjectionItem> items = List.of(item(33, 3, 0, 1, "general-spec", BODY_A));
        for (SkillStage stage : List.of(SkillStage.F2_EXTRACT, SkillStage.CASE_GEN,
                SkillStage.SCRIPT_GEN, SkillStage.REPAIR_LOOP)) {
            assertTrue(assembler.assemble(stage, 100_000, items).segment().contains("general-spec"),
                    "role=3 must enter every stage: " + stage);
        }
    }

 
    @Test
    void disabledSkillIsExcludedAndLeavesNoTrace() {
        List<SkillInjectionItem> items = List.of(item(44, 3, 0, 0, "disabled-item", BODY_A));
        SkillAssembly r = assembler.assemble(SkillStage.SCRIPT_GEN, 100_000, items);
        assertEquals("", r.segment());
        assertTrue(r.usageTraces().isEmpty(), "a disabled item consumes nothing and leaves no trace");
    }

    
    @Test
    void segmentOrdersItemsByDescendingPriority() {
        List<SkillInjectionItem> items = List.of(
                item(1, 3, 10, 1, "low-prio", BODY_B),
                item(2, 3, 90, 1, "high-prio", BODY_A),
                item(3, 3, 50, 1, "mid-prio", BODY_B));
        SkillAssembly r = assembler.assemble(SkillStage.CASE_GEN, 1_000_000, items);
        int hi = r.segment().indexOf("high-prio");
        int mid = r.segment().indexOf("mid-prio");
        int lo = r.segment().indexOf("low-prio");
        assertTrue(hi >= 0 && hi < mid && mid < lo, "segment order must be high then mid then low: " + r.segment());
    }

    
    @Test
    void overBudgetDropsLowestPriorityAndWarnsWithoutThrowing() {
        SkillInjectionItem hi = item(1, 3, 90, 1, "alpha", BODY_A);
        SkillInjectionItem lo = item(2, 3, 10, 1, "beta", BODY_B);
        int estA = assembler.assemble(SkillStage.CASE_GEN, 1_000_000, List.of(hi)).estTokens();
        int estAB = assembler.assemble(SkillStage.CASE_GEN, 1_000_000, List.of(hi, lo)).estTokens();
        int budget = estA + (estAB - estA) / 2;
        SkillAssembly r = assembler.assemble(SkillStage.CASE_GEN, budget, List.of(lo, hi));
        assertTrue(r.segment().contains("alpha"), "the high-priority item must be kept");
        assertFalse(r.segment().contains("beta"), "the low-priority item must be dropped");
        assertEquals(1, r.injectedCount());
        assertEquals(1, r.droppedCount());
        assertNotNullWarn(r.warnMessage());
        assertTrue(r.warnMessage().contains("已省略 1 项"), "warn must carry the dropped count: " + r.warnMessage()); // no-cjk-keep: pins the production over-budget warn sentence literal in LlmPromptAssembler
        assertEquals(0, trace(r, 1).dropped());
        assertEquals(1, trace(r, 2).dropped());
    }

    
    @Test
    void tinyBudgetDropsEverythingLeavingEmptySegmentAndFullWarn() {
        List<SkillInjectionItem> items = List.of(
                item(7, 3, 0, 1, "seven", BODY_A), item(8, 3, 0, 1, "eight", BODY_B));
        SkillAssembly r = assembler.assemble(SkillStage.SCRIPT_GEN, 5, items);
        assertEquals("", r.segment());
        assertEquals(0, r.injectedCount());
        assertEquals(2, r.droppedCount());
        assertTrue(r.warnMessage().contains("已省略 2 项"), r.warnMessage()); // no-cjk-keep: pins the production over-budget warn sentence literal in LlmPromptAssembler
        assertEquals(0, r.estTokens());
    }

    
    @Test
    void emptyOrNullCollectionCausesNoDamage() {
        SkillAssembly r = assembler.assemble(SkillStage.CASE_GEN, 100_000, List.of());
        assertEquals("", r.segment());
        assertTrue(r.usageTraces().isEmpty());
        assertNull(r.warnMessage());
        assertEquals(0, r.injectedCount());
        assertEquals("", assembler.assemble(SkillStage.CASE_GEN, 100_000, null).segment());
    }

    
    @Test
    void traceCarriesVersionSnapshotAndStageCode() {
        List<SkillInjectionItem> items = List.of(item(99, 1, 0, 1, "spec-doc", BODY_A));
        SkillAssembly r = assembler.assemble(SkillStage.SCRIPT_GEN, 1_000_000, items);
        SkillUsageTrace t = trace(r, 99);
        assertEquals(2, t.version(), "the trace version is the item version at consumption time");
        assertEquals(3, t.stage(), "SCRIPT_GEN maps to stage value 3 by enum contract");
        assertEquals(SkillStage.SCRIPT_GEN.code(), t.stage());
    }

    
    @Test
    void blankBodyItemIsExcluded() {
        List<SkillInjectionItem> items = List.of(item(5, 3, 0, 1, "blank-item", "   "));
        assertEquals("", assembler.assemble(SkillStage.CASE_GEN, 100_000, items).segment());
    }

    private static void assertNotNullWarn(String w) {
        assertTrue(w != null && !w.isBlank(), "warn must not be empty");
    }

    private static SkillUsageTrace trace(SkillAssembly r, long skillId) {
        return r.usageTraces().stream()
                .filter(t -> t.skillId() == skillId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing usage trace for skillId=" + skillId));
    }
}
