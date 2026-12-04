package com.sixbean.testpike.core.appauto.domain.service;

import com.sixbean.testpike.common.util.LocaleBundleText;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Pins the wording of the engine availability missing reasons: the bundle
 * keeps the exact sentences the engine panel has always carried, and
 * positional values must be substituted without number grouping.
 */
class AppautoAvailabilityNoticeContractTest {

    private static final String BUNDLE = "locales.appauto-availability";

    @Test
    void disabledReasonNamesTheEngineAndTheWayBack() {
        // no-cjk-keep: locale payload under test
        assertEquals("引擎「Mobilewright」已停用/下架，不在用户可选面——如需启用请到引擎中心（管理）恢复上架",
                LocaleBundleText.text(BUNDLE, "disabled.reason", "Mobilewright"));
    }

    @Test
    void noOnlineReasonKeepsTheHeartbeatExplanation() {
        // no-cjk-keep: locale payload under test
        assertEquals("当前无在线执行器——引擎可用性待执行器注册心跳后自动刷新",
                LocaleBundleText.text(BUNDLE, "noOnline.reason"));
    }

    @Test
    void notReportedReasonCarriesCountEngineAndInstallHint() {
        String reason = LocaleBundleText.text(BUNDLE, "notReported.reason", "3", "Appium");
        // no-cjk-keep: locale payload under test
        assertEquals("在线执行器 3 台均未上报「Appium」能力——请在执行器机安装对应引擎运行时并重新注册"
                        + // no-cjk-keep: locale payload under test
                        "（能力=执行器自探测如实上报，缺件不申报）；安装指引见引擎中心",
                reason);
        assertFalse(reason.contains("{0}"), "count placeholder must be substituted");
        assertFalse(reason.contains("{1}"), "engine placeholder must be substituted");
    }

    @Test
    void countsAreNotGroupedAsNumbers() {
        String reason = LocaleBundleText.text(BUNDLE, "notReported.reason", "1234", "Appium");
        assertFalse(reason.contains("1,234"), "online count must stay verbatim");
    }

    @Test
    void healthFaceNotePointsAtTheThreeFacets() {
        // no-cjk-keep: locale payload under test
        assertEquals("对账口径=引擎目录 ∩ 执行器能力上报两面；机器面缺件明细（版本/工具/探针）请到引擎中心「体检」页查看（三面）",
                LocaleBundleText.text(BUNDLE, "healthFace.note"));
    }
}
