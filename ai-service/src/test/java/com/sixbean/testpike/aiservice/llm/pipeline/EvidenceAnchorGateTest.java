package com.sixbean.testpike.aiservice.llm.pipeline;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L2 two-way fixtures for the built-in verification gate: an anchored answer
 * passes untouched, an assertion without any checkable anchor is named exactly
 * once through the reminder text, and the reminder itself points at the two
 * honest exits (attach an anchor, or restate as an assumption marked unverified).
 */
class EvidenceAnchorGateTest {

    @Test
    void citationAnchoredAnswerFinishesUntouched() {
        String answer = "结论：登录链路按 [C1] 文档配置，超时项见 [C2]。"; // no-cjk-keep: conclusion-marker corpus the gate must detect
        assertNull(EvidenceAnchorGate.finishNudgeOrNull(answer, List.of()),
                "an answer leaning on [C<n>] citations is already anchored");
    }

    @Test
    void evidenceNoteAnchoredAnswerFinishesUntouched() {
        String answer = "共 128 条用例（依据：tp_case 查询返回）"; // no-cjk-keep: evidence-note corpus marker the gate must detect
        assertNull(EvidenceAnchorGate.finishNudgeOrNull(answer, List.of("用例总数 128 条")), // no-cjk-keep: tool-evidence corpus row matched against the answer
                "ledger-style evidence-note markers count as checkable anchors");
    }

    @Test
    void unanchoredAssertiveAnswerGetsOneReminder() {
        String answer = "综上，共 300 条用例覆盖全部需求。"; // no-cjk-keep: summarizing-claim corpus the gate must flag
        String nudge = EvidenceAnchorGate.finishNudgeOrNull(answer, List.of());
        assertNotNull(nudge, "an asserted count with no anchor and no tool evidence must be named");
        assertTrue(nudge.contains("300"), "the reminder must quote the offending figure: " + nudge);
        assertTrue(nudge.contains("未验证"), "the reminder must name the honest fallback marking: " + nudge); // no-cjk-keep: pins the ledger marker literal the reminder tells the model to write
    }

    @Test
    void unanchoredAssertiveSentenceWithoutFiguresStillReminds() {
        String nudge = EvidenceAnchorGate.finishNudgeOrNull(
                "结论：该缺陷已在全部环境修复。", List.of()); // no-cjk-keep: no-figure assertive corpus fixture
        assertNotNull(nudge, "assertive wording without any anchor is a no-anchor assertion too");
        assertTrue(nudge.contains("anchor"), "reminder must ask for a checkable anchor: " + nudge);
    }

    @Test
    void plainConversationalAnswerWithoutClaimsIsSilent() {
        assertNull(EvidenceAnchorGate.finishNudgeOrNull(
                "好的，我先帮你梳理一下思路，随时可以继续。", List.of()), // no-cjk-keep: small-talk corpus that must stay silent
                "the door must not chase small talk — no assertive marker, no quantity claim");
    }

    @Test
    void reminderQuotesTheSentenceCarryingTheOffendingFigure() {
        // Revision rounds kept exhausting on this signature because the
        // reminder named only a bare number fragment with no position —
        // in a long script draft the model cannot tell which sentence to
        // anchor. The fix surface is the wording only: the same input must
        // still trigger exactly one reminder for the same fragment.
        String answer = "打开设置页后等待响应。重试 5 次后仍未恢复，综上，服务持续不可用。"; // no-cjk-keep: figure-claim corpus the gate must flag
        String nudge = EvidenceAnchorGate.finishNudgeOrNull(
                answer, List.of("打开设置页后等待响应")); // no-cjk-keep: evidence row without the figure
        assertNotNull(nudge, "an unbacked figure still needs one reminder");
        assertTrue(nudge.contains("5 次"), "the reminder must keep quoting the fragment: " + nudge); // no-cjk-keep: fragment quoted from the Chinese fixture
        assertTrue(nudge.contains("(in: \"重试 5 次后仍未恢复"), "the reminder must quote the offending sentence so the model can locate it: " + nudge); // no-cjk-keep: pins the Chinese location snippet quoted from the fixture above
    }

    @Test
    void reminderBoundsLocationsSoTheVerdictTailSurvivesTheErrorColumn() {
        // error_msg is VARCHAR(500) and other residual claims share the join,
        // so quoted locations are bounded: at most two sentence quotes plus a
        // plain remainder count (same family lesson as the repeated-guidance
        // truncation fixed for the posture contract).
        StringBuilder answer = new StringBuilder("综上："); // no-cjk-keep: summarizing-claim corpus
        for (int i = 0; i < 8; i++) {
            answer.append("本批结果共 ").append(11 + i).append(" 条；"); // no-cjk-keep: figure-claim corpus
        }
        String nudge = EvidenceAnchorGate.finishNudgeOrNull(answer.toString(), List.of());
        assertNotNull(nudge);
        int quotes = nudge.split("\\(in: ", -1).length - 1;
        assertTrue(quotes <= 2, "at most two sentence quotes, got " + quotes + ": " + nudge);
        assertTrue(nudge.contains("+6 more"), "remaining offenders must be counted, not dropped: " + nudge);
        assertTrue(nudge.length() < 460, "the reminder must leave budget for the reject prefix: len=" + nudge.length());
    }

    @Test
    void wholeAnswerReminderAlsoNamesTheAssertiveSentence() {
        String nudge = EvidenceAnchorGate.finishNudgeOrNull(
                "今天先对齐范围。结论：该缺陷已在全部环境修复。", List.of()); // no-cjk-keep: no-figure assertive corpus fixture
        assertNotNull(nudge, "assertive wording without any anchor is still a no-anchor assertion");
        assertTrue(nudge.contains("(in: \"结论：该缺陷已在全部环境修复"), "the figure-free branch must point at the assertive sentence too: " + nudge); // no-cjk-keep: pins the Chinese location snippet quoted from the fixture above
    }

    @Test
    void sourcedFiguresStillNeedNoAnchorReminder() {
        String answer = "统计结果：共 128 条用例，通过率 92.5%。"; // no-cjk-keep: statistics-claim corpus the gate must flag
        String nudge = EvidenceAnchorGate.finishNudgeOrNull(
                answer, List.of("用例总数 128 条；通过 118 条，通过率 92.5%")); // no-cjk-keep: tool-evidence corpus rows matching the figures
        assertNull(nudge, "numbers proven by tool returns satisfy the evidence-first clause");
    }
}
