package com.sixbean.testpike.aiservice.llm.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Project-memory assembly contract : distilled memory
 * entries ride the SINGLE SKILL assembly channel (kind=1 items) — they share
 * the budget/drop machinery but NEVER produce tp_skill_usage traces (memory
 * rows are not SKILLs; their accounting face is tp_ai_ctx_memory.hit_count).
 * <p>Assertions: ① memory bodies visible in the segment after all SKILLs;
 * ② newest-first order inside memory; ③ traces contain skill ids only;
 * ④ budget-dropped memory is NOT counted as a hit.
 */
class LlmPromptAssemblerMemoryTest {

    private final LlmPromptAssembler assembler = new LlmPromptAssembler(new TokenCounter());

    private static SkillInjectionItem skill(long id, int priority, String body) {
        return new SkillInjectionItem(id, 1, 3, priority, 1, "SKILL-" + id, body,
                SkillInjectionItem.KIND_SKILL);
    }

    private static SkillInjectionItem memory(long id, String body) {
        return new SkillInjectionItem(id, 0, 3, 0, 1, "Project memory", body,
                SkillInjectionItem.KIND_MEMORY);
    }

    @Test
    void memoryEntriesRideInjectionSegmentWithoutSkillTracesNewestFirst() {
        SkillAssembly result = assembler.assemble(SkillStage.CASE_GEN, 4000, List.of(
                skill(11, 5, "API assertions must be explicit"),
                memory(21, "API naming uses camel case"),
                memory(22, "no hard sleep waits allowed")));

        assertTrue(result.segment().contains("API naming uses camel case"), "memory one missing: " + result.segment());
        assertTrue(result.segment().contains("no hard sleep waits allowed"), "memory two missing: " + result.segment());
        assertEquals(List.of(11L),
                result.usageTraces().stream().map(SkillUsageTrace::skillId).toList(),
                "memory entries never write tp_skill_usage traces");
        assertEquals(List.of(22L, 21L), result.memoryHitIds(), "injected hits ordered newest first");
    }

    @Test
    void memoryDroppedByBudgetIsNotCountedAsHit() {
        SkillAssembly result = assembler.assemble(SkillStage.CASE_GEN, 8, List.of(
                skill(11, 5, "long skill body long skill body long skill body long skill body"),
                memory(21, "long project memory content long project memory content")));

        assertEquals(List.of(), result.memoryHitIds(), "dropped memory is not counted as a hit");
        assertEquals(2, result.droppedCount());
        assertEquals(1, result.usageTraces().size(), "traces contain only the single SKILL entry");
    }
}
