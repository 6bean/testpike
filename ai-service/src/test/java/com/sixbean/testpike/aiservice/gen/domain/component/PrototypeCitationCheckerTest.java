package com.sixbean.testpike.aiservice.gen.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Prototype citation checker contracts (stage-2 picture plane, tail of the
 * steps-visual-enhancement package): identifiers are read ONLY from the card
 * region (the appended reference-rules example never counts), generic script
 * words are dropped so they cannot fake a citation, and a zero-citation draft
 * against an identifier-bearing card yields exactly one named dispute that
 * rides the existing deliberation ring's targeted revision (one feedback
 * round, no second loop component). An identifier-free or absent picture
 * segment audits nothing and passes silently — the no-picture stock flows
 * keep their legacy behaviour byte-for-byte.
 */
class PrototypeCitationCheckerTest {

    private final FidelityGate gate = new FidelityGate();

    /** Card region + rules tail, mirroring PrototypeStepSummaryBridge output. */
    private static String segmentWithIds() {
        return PrototypeStepSummaryBridge.SEGMENT_ANCHOR + "\n"
                + "- 图#7（页面：登录页）\n"
                + "字段：loginUsername（必填）\n"
                + "字段：gldField03Zq（必填）\n"
                + "按钮：submitOrderBtn\n"
                + "视觉参照规则：步骤的 target 与 action 描述必须对齐（示例 css/input 不得算控件标识）\n";
    }

    @Test
    void readsIdentifiersFromCardRegionOnly() {
        List<String> ids = PrototypeStepSummaryBridge.controlIdentifiers(segmentWithIds());
        assertTrue(ids.contains("loginUsername"), () -> "ids=" + ids);
        assertTrue(ids.contains("gldField03Zq"), () -> "ids=" + ids);
        assertTrue(ids.contains("submitOrderBtn"), () -> "ids=" + ids);
        assertFalse(ids.contains("css"));
        assertFalse(ids.contains("input"));
        assertTrue(PrototypeStepSummaryBridge.controlIdentifiers(null).isEmpty());
        assertTrue(PrototypeStepSummaryBridge.controlIdentifiers("").isEmpty());
    }

    @Test
    void identifierOnlyInsideRulesBlockIsNotAnAuditTarget() {
        String segment = PrototypeStepSummaryBridge.SEGMENT_ANCHOR + "\n"
                + "- 图#8（页面：结算页）\n"
                + "字段清单见原型说明\n"
                + "视觉参照规则：示例 loginUsername 出现在指令区不算卡片标识\n";
        assertTrue(PrototypeStepSummaryBridge.controlIdentifiers(segment).isEmpty());
    }

    @Test
    void zeroCitationDraftFeedsOneNamedDispute() {
        List<String> disputes = gate.prototypeCitationDisputes(
                "{\"action\":\"input\",\"target\":{\"css\":\"#user-name\"},"
                        + "\"description\":\"在用户名输入框输入合法值\"}",
                segmentWithIds());
        assertEquals(1, disputes.size(), () -> "disputes=" + disputes);
        assertTrue(disputes.get(0).contains("loginUsername"), () -> disputes.toString());
    }

    @Test
    void singleVerbatimCitationPasses() {
        List<String> disputes = gate.prototypeCitationDisputes(
                "{\"action\":\"input\",\"target\":{\"css\":\"#gldField03Zq\"},"
                        + "\"description\":\"在控件 gldField03Zq 输入合法值（来源 图#7）\"}",
                segmentWithIds());
        assertTrue(disputes.isEmpty(), () -> "disputes=" + disputes);
    }

    /**
     * Batch-33 shape: the identifier landed only inside a css target while
     * every step description stayed semantic — the old anywhere-check waved
     * it through and the stored steps carried no reviewable prototype
     * evidence. A parseable step draft must cite at least one identifier
     * inside a step description, a selector-only citation still disputes.
     */
    @Test
    void selectorOnlyCitationStillDisputes() {
        List<String> disputes = gate.prototypeCitationDisputes(
                "[{\"action\":\"input\",\"target\":{\"css\":\"#gldField03Zq\"}," // no-cjk-keep: CJK step fixture
                        + "\"description\":\"在用户名输入框输入合法值\"}," // no-cjk-keep: CJK step fixture
                        + "{\"action\":\"click\",\"target\":{\"css\":\"#go\"}," // no-cjk-keep: CJK step fixture
                        + "\"description\":\"点击提交按钮\"}]", // no-cjk-keep: CJK step fixture
                segmentWithIds());
        assertEquals(1, disputes.size(), () -> "disputes=" + disputes);
        assertTrue(disputes.get(0).contains("步骤描述"), () -> disputes.toString()); // no-cjk-keep: dispute wording anchor
    }

    /** The mirror case: wording cites, the locator need not. */
    @Test
    void descriptionOnlyCitationPasses() {
        List<String> disputes = gate.prototypeCitationDisputes(
                "{\"action\":\"input\",\"target\":{\"css\":\"#user-name\"}," // no-cjk-keep: CJK step fixture
                        + "\"description\":\"在控件 gldField03Zq 输入合法值（来源 图#7）\"}", // no-cjk-keep: CJK step fixture
                segmentWithIds());
        assertTrue(disputes.isEmpty(), () -> "disputes=" + disputes);
    }

    /** Multi-step drafts pass when ANY step description carries the citation. */
    @Test
    void anyStepDescriptionCitationPassesMultiStepDraft() {
        List<String> disputes = gate.prototypeCitationDisputes(
                "[{\"action\":\"navigate\",\"target\":{\"url\":\"/login\"}," // no-cjk-keep: CJK step fixture
                        + "\"description\":\"打开登录页\"," // no-cjk-keep: CJK step fixture
                        + "\"expected\":\"登录表单\"}," // no-cjk-keep: CJK step fixture
                        + "{\"action\":\"input\",\"target\":{\"css\":\"#u\"}," // no-cjk-keep: CJK step fixture
                        + "\"description\":\"输入 loginUsername 对应的值\"}]", // no-cjk-keep: CJK step fixture
                segmentWithIds());
        assertTrue(disputes.isEmpty(), () -> "disputes=" + disputes);
    }

    /**
     * Drafts without any description-bearing step chunk (unparseable prose or
     * non-step payloads) keep the legacy anywhere-check byte-for-byte — the
     * tightening only binds step drafts where the review plane is real.
     */
    @Test
    void unparseableDraftKeepsLegacyAnywhereCheck() {
        assertTrue(gate.prototypeCitationDisputes(
                "plain prose mentioning gldField03Zq once", segmentWithIds()).isEmpty());
        assertEquals(1, gate.prototypeCitationDisputes(
                "plain prose citing nothing", segmentWithIds()).size());
    }

    @Test
    void blankOrIdentifierFreeSegmentAuditsNothing() {
        assertEquals(0, gate.prototypeCitationDisputes("{\"action\":\"click\"}", "").size());
        assertEquals(0, gate.prototypeCitationDisputes(null, segmentWithIds()).size());
        String segment = PrototypeStepSummaryBridge.SEGMENT_ANCHOR + "\n"
                + "- 图#9（页面：首页）\n导航：顶部菜单\n";
        assertTrue(gate.prototypeCitationDisputes("{\"action\":\"click\"}", segment).isEmpty());
    }
}
