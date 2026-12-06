package com.sixbean.testpike.common.util;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The save-gate variable-chain refusal must carry the same candidate hint the
 * executor raises (closest declared names first, then the configuration entry
 * path), appended after the legacy sentence byte-identical. Cap comes from the
 * caller: the overload without arguments ships the hot-key default so every
 * generation-time caller keeps a hint even before wiring configuration reads.
 */
class ActionJsonValidatorVarCandidateTest {

    private static String envelope(String valueRef) {
        return "{\"version\":\"v2\",\"caseId\":\"c1\",\"env\":\"dev\","
                + "\"setup\":[{\"action\":\"wait\",\"saveAs\":\"username\"},"
                + "{\"action\":\"wait\",\"saveAs\":\"session\"}],"
                + "\"steps\":[{\"action\":\"input\",\"target\":{\"name\":\"u\"},"
                + "\"value\":\"" + valueRef + "\"}]}";
    }

    private static String varChainError(List<String> errors) {
        return errors.stream().filter(e -> e.startsWith("未定义变量引用 ")).findFirst().orElse("");
    }

    @Test
    void singleMissingVarNamesClosestDeclaredAndEntryPath() {
        ActionCheckResult result = new ActionJsonValidator().validate(envelope("{{VAR:usernme}}"));
        assertFalse(result.passed());
        String line = varChainError(result.errors());
        assertTrue(line.startsWith("未定义变量引用 {{VAR:usernme}}（v2.22 变量链：" +
                "仅前序步 saveAs/capture 声明可引用——检查造数步是否遗漏）"),
                "legacy sentence must stay byte-identical in front of the hint: " + line);
        assertTrue(line.contains("；最接近的已有键：username"), line);
        assertTrue(line.contains("；配置入口：用例管理 → 步骤 → 保存为变量"), line);
    }

    @Test
    void multipleMissingVarsUsePrefixedForms() {
        ActionCheckResult result = new ActionJsonValidator()
                .validate(envelope("{{VAR:usernme}} {{VAR:sesion}}"));
        String line = varChainError(result.errors());
        assertTrue(line.contains("usernme->username"), line);
        assertTrue(line.contains("sesion->session"), line);
    }

    @Test
    void zeroCapKeepsEntryPathAndSilencesCandidates() {
        ActionCheckResult result = new ActionJsonValidator()
                .validate(envelope("{{VAR:usernme}}"), Set.of(), 0, "zh");
        String line = varChainError(result.errors());
        assertFalse(line.contains("最接近的已有键"), line);
        assertTrue(line.contains("配置入口：用例管理"), line);
    }

    @Test
    void englishTrackRendersEnglishCandidates() {
        ActionCheckResult result = new ActionJsonValidator()
                .validate(envelope("{{VAR:usernme}}"), Set.of(), 3, "en-US");
        String line = varChainError(result.errors());
        assertTrue(line.contains("; closest existing keys: username"), line);
        assertTrue(line.contains("; configure at: Test Cases -> step -> Save as variable"), line);
    }

    @Test
    void noDeclaredVarsStillCarriesEntryPath() {
        ActionCheckResult result = new ActionJsonValidator().validate(
                "{\"version\":\"v2\",\"caseId\":\"c1\",\"env\":\"dev\","
                        + "\"steps\":[{\"action\":\"input\",\"target\":{\"name\":\"u\"},"
                        + "\"value\":\"{{VAR:orphan}}\"}]}");
        String line = varChainError(result.errors());
        assertFalse(line.contains("最接近的已有键"), line);
        assertTrue(line.contains("；配置入口：用例管理 → 步骤 → 保存为变量"), line);
    }

    @Test
    void twoArgValidateDefaultsToShippedCap() {
        ActionCheckResult four = new ActionJsonValidator()
                .validate(envelope("{{VAR:usernme}}"), Set.of(), null, null);
        ActionCheckResult legacy = new ActionJsonValidator()
                .validate(envelope("{{VAR:usernme}}"), Set.of());
        assertEquals(varChainError(legacy.errors()), varChainError(four.errors()),
                "null cap must fall back to the shipped default, not to silence");
        assertTrue(varChainError(four.errors()).contains("最接近的已有键：username"));
    }
}
