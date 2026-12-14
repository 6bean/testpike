package com.sixbean.testpike.common.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Same-signature posture violations ride ONE remediation segment with a
 * merged step list, so repeated guidance text cannot push the joined verdict
 * tail (the key-surface guide) out of the 500-char error column. The
 * violation judgement itself is untouched.
 */
class ScriptStyleContractDescribeMergeTest {

    private static final String CREDENTIAL_SUGGESTION =
            "凭据与敏感数据改用占位符注入：{{ENV:键名}}（环境）或 {{DATA:键名}}（数据池），禁止字面量入库入日志"; // no-cjk-keep: LLM revision feedback corpus (business content)

    @Test
    void sameCategoryStepsShareOneRemediationSegmentWithStepList() {
        List<ScriptStyleViolation> violations = List.of(
                new ScriptStyleViolation(3, ScriptStyleContract.CATEGORY_PLAINTEXT_CREDENTIAL,
                        "第 3 步向口令/凭据类字段直接写入明文值", CREDENTIAL_SUGGESTION), // no-cjk-keep: LLM revision feedback corpus (business content)
                new ScriptStyleViolation(7, ScriptStyleContract.CATEGORY_PLAINTEXT_CREDENTIAL,
                        "第 7 步向口令/凭据类字段直接写入明文值", CREDENTIAL_SUGGESTION), // no-cjk-keep: LLM revision feedback corpus (business content)
                new ScriptStyleViolation(2, ScriptStyleContract.CATEGORY_HARD_WAIT,
                        "第 2 步使用固定等待", "改用显式等待条件")); // no-cjk-keep: LLM revision feedback corpus (business content)

        String described = ScriptStyleContract.describe(violations);

        assertTrue(described.contains("第 3/7 步[PLAINTEXT_CREDENTIAL]"), described); // no-cjk-keep: LLM revision feedback corpus (business content)
        assertTrue(described.contains("向口令/凭据类字段直接写入明文值"), described); // no-cjk-keep: LLM revision feedback corpus (business content)
        assertEquals(1, described.split("凭据与敏感数据改用占位符注入", -1).length - 1, described); // no-cjk-keep: LLM revision feedback corpus (business content)
        assertTrue(described.contains("第 2 步[HARD_WAIT]"), described); // no-cjk-keep: LLM revision feedback corpus (business content)
        assertEquals(2, described.split("整改：", -1).length - 1, described); // no-cjk-keep: LLM revision feedback corpus (business content)
    }

    @Test
    void unlistedRemainderKeepsItsCountLine() {
        List<ScriptStyleViolation> violations = new java.util.ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            violations.add(new ScriptStyleViolation(i, ScriptStyleContract.CATEGORY_STEP_DESC,
                    "第 " + i + " 步描述缺动作-" + i, "补齐动作描述-" + i)); // no-cjk-keep: LLM revision feedback corpus (business content)
        }

        String described = ScriptStyleContract.describe(violations);

        assertTrue(described.contains("另有 2 条同类违例未列出"), described); // no-cjk-keep: LLM revision feedback corpus (business content)
    }
}
