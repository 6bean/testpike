package com.sixbean.testpike.aiservice.gen.domain.component;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StepBodyContractTest {

    @Test
    void stripsEvidenceClauseCarryingLedgerCodes() {
        String raw = "断言「主营品牌资料编辑」配置行的「页面权限」字段值精确等于“是”"
                + "（依据：doc:9085 chunk148470 evidence「页面权限：是」，需求 id=23524）";
        StepBodyContract.CleanResult result = StepBodyContract.clean(raw);
        assertFalse(result.body().contains("依据"), "evidence marker must leave the body");
        assertFalse(result.body().contains("doc:9085"), "document ledger code must leave the body");
        assertFalse(result.body().contains("chunk148470"), "chunk code must leave the body");
        assertFalse(result.body().contains("23524"), "requirement id must leave the body");
        assertTrue(result.body().startsWith("断言「主营品牌资料编辑」"), "assertion text is kept");
        assertTrue(result.relocatedCodes().contains("doc:9085"), "code is relocated, not dropped silently");
        assertTrue(result.relocatedCodes().contains("requirement=23524"), "requirement id is relocated");
    }

    @Test
    void stripsTraceabilityMarkers() {
        StepBodyContract.CleanResult result =
                StepBodyContract.clean("断言直接 URL 访问同样正常打开新增页面（覆盖验收标准①）");
        assertFalse(result.body().contains("覆盖验收标准"), "traceability marker must leave the body");
        assertEquals("断言直接 URL 访问同样正常打开新增页面", result.body());
    }

    @Test
    void stripsStoryAndChunkLedgerBlock() {
        StepBodyContract.CleanResult result = StepBodyContract.clean(
                "断言查询结果数 = 1（依据 [C1] storyId=23527 chunkIds=[148470] evidence「数据权限：无」）");
        assertFalse(result.body().contains("storyId"));
        assertFalse(result.body().contains("chunkIds"));
        assertEquals("断言查询结果数 = 1", result.body());
        assertTrue(result.relocatedCodes().stream().anyMatch(c -> c.startsWith("story")));
    }

    @Test
    void keepsPlainActionStepByteForByte() {
        String raw = "点击「新增」按钮，打开主营品牌资料新增页面。";
        StepBodyContract.CleanResult result = StepBodyContract.clean(raw);
        assertEquals(raw, result.body());
        assertTrue(result.relocatedCodes().isEmpty());
        assertFalse(result.relaxed());
    }

    @Test
    void keepsPendingHonestMarker() {
        String raw = "断言页面展示积分余额不足提示，且提示文本包含“余额不足”（具体完整文案待确认）";
        StepBodyContract.CleanResult result = StepBodyContract.clean(raw);
        assertEquals(raw, result.body(), "pending marker is an honest note owned by review, not a ledger code");
        assertFalse(result.relaxed());
    }

    @Test
    void neverBlanksAStepWhoseBodyIsAllMetadata() {
        String raw = "依据：doc:9085 chunk148470";
        StepBodyContract.CleanResult result = StepBodyContract.clean(raw);
        assertEquals(raw, result.body(), "metadata-only text is reported, never emptied");
        assertTrue(result.relaxed());
        assertFalse(result.relocatedCodes().isEmpty());
    }

    @Test
    void keepsParentheticalThatIsPartOfTheJudgement() {
        String raw = "断言列表展示新增的 3 条记录（覆盖全部品牌类目）且排序按更新时间倒序";
        StepBodyContract.CleanResult result = StepBodyContract.clean(raw);
        assertEquals(raw, result.body(), "a plain parenthetical is judgement content, not narration");
        assertTrue(result.relocatedCodes().isEmpty());
    }

    @Test
    void promptBlockNamesTheBanAndTheAnchorHome() {
        assertFalse(StepBodyContract.BLOCK.isBlank());
        assertTrue(StepBodyContract.BLOCK.contains("步骤正文"));
        assertTrue(StepBodyContract.BLOCK.contains("锚字段"));
    }
}
