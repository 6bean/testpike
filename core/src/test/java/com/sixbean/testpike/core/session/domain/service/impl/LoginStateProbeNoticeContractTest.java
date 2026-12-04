package com.sixbean.testpike.core.session.domain.service.impl;

import com.sixbean.testpike.common.util.LocaleBundleText;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the probe sentence bundle: every key the service reads renders
 * the wording the probe door showed before the sentences moved out of code,
 * with positional values filled in place.
 */
class LoginStateProbeNoticeContractTest {

    private static final String BUNDLE = "locales.session-probe";

    @Test
    void methodRefusalNamesTheReceivedVerbAndTheRepairPlace() {
        String detail = LocaleBundleText.text(BUNDLE, "probe.refusal.method.detail", "DELETE");
        assertTrue(detail.contains("只接受 GET / POST / PUT，收到：DELETE"), detail); // no-cjk-keep: locale payload under test
        assertTrue(detail.contains("立即测试"), detail); // no-cjk-keep: locale payload under test
        assertEquals("请求方式不支持", LocaleBundleText.text(BUNDLE, "probe.refusal.method.title")); // no-cjk-keep: locale payload under test
    }

    @Test
    void missingMaterialSentenceNamesTheLedgerRow() {
        String detail = LocaleBundleText.text(BUNDLE, "probe.refusal.noMaterial.detail", "sso-main");
        assertTrue(detail.contains("登录态「sso-main」"), detail); // no-cjk-keep: locale payload under test
        assertTrue(detail.contains("登录态账本"), detail); // no-cjk-keep: locale payload under test
    }

    @Test
    void unknownVerdictNoteCarriesStatusAndLocation() {
        String withLocation = LocaleBundleText.text(BUNDLE, "probe.verdict.unknownNote", "304",
                LocaleBundleText.text(BUNDLE, "probe.verdict.location", "/login"));
        assertTrue(withLocation.contains("304"), withLocation);
        assertTrue(withLocation.contains("Location=/login"), withLocation);
        String withoutLocation = LocaleBundleText.text(BUNDLE, "probe.verdict.unknownNote", "204", "");
        assertTrue(withoutLocation.contains("204"), withoutLocation);
        assertTrue(!withoutLocation.contains("Location="), withoutLocation);
    }

    @Test
    void snapshotFieldErrorNamesTheFieldTwice() {
        String detail = LocaleBundleText.text(BUNDLE, "probe.error.missingField", "token", "token");
        assertEquals(2, detail.split("token", -1).length - 1, detail);
        assertTrue(detail.contains("快照 JSON 里缺少"), detail); // no-cjk-keep: locale payload under test
    }

    @Test
    void beginDetailKeepsTheProjectLineUngrouped() {
        String detail = LocaleBundleText.text(BUNDLE, "probe.begin.detail", "1234567", "cookie",
                LocaleBundleText.text(BUNDLE, "probe.meta.undeclared"),
                LocaleBundleText.text(BUNDLE, "probe.meta.never"));
        assertTrue(detail.contains("项目 #1234567"), detail); // no-cjk-keep: locale payload under test
        assertTrue(detail.contains("声明过期: 未声明"), detail); // no-cjk-keep: locale payload under test
        assertTrue(detail.contains("上次验证: 从未"), detail); // no-cjk-keep: locale payload under test
    }
}
