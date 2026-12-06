package com.sixbean.testpike.common.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Canonical reference shape contract on the save gate (colon grammar pass).
 *
 * Production sides emit the colon uppercase grammar {{GLOBAL:key}} and
 * {{RUN:key}}; the legacy dot grammar {{global.key}} / {{RUN.key}} stays
 * accepted forever on the resolve side. The variable-chain semantics of the
 * RUN family must not branch on shape: declared names pass, undeclared ones
 * are refused identically for both dot and colon forms.
 */
class CanonicalReferenceShapeContractTest {

    private static String envelope(String valueRef) {
        return "{\"version\":\"v2\",\"caseId\":\"c1\",\"env\":\"dev\","
                + "\"setup\":[{\"action\":\"wait\",\"saveAs\":\"username\"},"
                + "{\"action\":\"wait\",\"saveAs\":\"session\"}],"
                + "\"steps\":[{\"action\":\"input\",\"target\":{\"name\":\"u\"},"
                + "\"value\":\"" + valueRef + "\"}]}";
    }

    private static List<String> errorsOf(String valueRef) {
        return new ActionJsonValidator().validate(envelope(valueRef)).errors();
    }

    private static boolean hasIllegalPlaceholder(List<String> errors) {
        return errors.stream().anyMatch(e -> e.startsWith("非法占位符 "));
    }

    private static String varChainError(List<String> errors) {
        return errors.stream().filter(e -> e.startsWith("未定义变量引用 "))
                .findFirst().orElse("");
    }

    @Test
    void canonicalGlobalColonPassesSaveGate() {
        List<String> errors = errorsOf("{{GLOBAL:total}}");
        assertFalse(hasIllegalPlaceholder(errors),
                "colon GLOBAL must be admitted by the whitelist grammar: " + errors);
    }

    @Test
    void canonicalRunColonHonoursVariableChain() {
        assertFalse(hasIllegalPlaceholder(errorsOf("{{RUN:username}}")));
        assertTrue(varChainError(errorsOf("{{RUN:usernme}}"))
                        .contains("{{RUN:usernme}}"),
                "undeclared RUN colon token must be refused on the chain");
    }

    @Test
    void legacyDotShapesStayAcceptedUnchanged() {
        assertFalse(hasIllegalPlaceholder(errorsOf("{{global.total}}")));
        assertFalse(hasIllegalPlaceholder(errorsOf("{{RUN.username}}")));
        assertTrue(varChainError(errorsOf("{{RUN.usernme}}"))
                        .contains("{{RUN.usernme}}"),
                "dot RUN chain semantics must not drift with the colon addition");
    }

    @Test
    void grammarRefusalTeachesCanonicalShape() {
        String line = errorsOf("{{bogus token}}").stream()
                .filter(e -> e.startsWith("非法占位符 ")).findFirst().orElse("");
        assertTrue(line.contains("{{GLOBAL:键}}/{{RUN:键}}"),
                "grammar sentence must teach the canonical colon shape: " + line);
    }
}
