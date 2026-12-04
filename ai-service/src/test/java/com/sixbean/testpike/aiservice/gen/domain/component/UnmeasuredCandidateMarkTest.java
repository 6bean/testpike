package com.sixbean.testpike.aiservice.gen.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unmeasured-candidate mark contracts (fidelity family, picture plane):
 * a {{ELEM:name}} reference that points at a prototype candidate must carry the
 * literal unmeasured wording in its step; references into confirmed elements,
 * legacy segments without a candidate block and marked steps all audit nothing
 * and pass silently (no-picture / no-candidate stock flows keep their shape).
 */
class UnmeasuredCandidateMarkTest {

    private final FidelityGate gate = new FidelityGate();

    private static final String LEDGER_SEGMENT =
            WebElementLedgerSummaryBridge.SEGMENT_ANCHOR + "\n"
            + "- 「登录按钮」（页 https://shop.example.com/p）主锚 css=#login\n"
            + "引用优先规则：略\n"
            + WebElementLedgerSummaryBridge.PROTO_SEGMENT_ANCHOR + "\n"
            + "- 「原型提交钮」（页 https://shop.example.com/p）主锚 css=#proto-submit（未实测）\n"
            + "引用候选规则：略\n";

    private static String step(String description, String target) {
        return "{\"steps\":[{\"description\":\"" + description
                + "\",\"target\":\"" + target + "\"}]}";
    }

    @Test
    void candidateReferenceWithoutMarkYieldsOneNamedDispute() {
        List<String> disputes = gate.unmeasuredCandidateMarkDisputes(
                step("点击原型提交钮", "{{ELEM:原型提交钮}}"), LEDGER_SEGMENT);
        assertEquals(1, disputes.size());
        assertTrue(disputes.get(0).contains("原型提交钮"),
                "the dispute names the offending element for the one-shot feedback");
    }

    @Test
    void markedStepPassesSilently() {
        assertEquals(List.of(), gate.unmeasuredCandidateMarkDisputes(
                step("点击原型提交钮（未实测）", "{{ELEM:原型提交钮}}"), LEDGER_SEGMENT));
    }

    @Test
    void confirmedReferenceNeedsNoMark() {
        assertEquals(List.of(), gate.unmeasuredCandidateMarkDisputes(
                step("点击登录按钮", "{{ELEM:登录按钮}}"), LEDGER_SEGMENT));
    }

    @Test
    void legacySegmentWithoutCandidatesAuditsNothing() {
        String legacy = WebElementLedgerSummaryBridge.SEGMENT_ANCHOR + "\n"
                + "- 「原型提交钮」（页 https://shop.example.com/p）主锚 css=#proto-submit\n"
                + "引用优先规则：略\n";
        assertEquals(List.of(), gate.unmeasuredCandidateMarkDisputes(
                step("点击原型提交钮", "{{ELEM:原型提交钮}}"), legacy));
    }
}
