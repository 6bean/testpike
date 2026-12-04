package com.sixbean.testpike.core.appauto.domain.service;

import com.sixbean.testpike.common.util.LocaleBundleText;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Pins the wording of the device reservation notifications: the bundle keeps
 * the exact sentences the notice rows have always carried, and positional
 * values must be substituted without number grouping.
 */
class AppautoReservationNoticeContractTest {

    private static final String BUNDLE = "locales.appauto-reservation";

    @Test
    void approvedNoticeRendersTheStoredWording() {
        // no-cjk-keep: locale payload under test
        assertEquals("设备预约已批准", LocaleBundleText.text(BUNDLE, "notify.approved.title"));
        assertEquals("您预约的设备（设备号 7，预约号 12，时段 09:00–10:30）已被批准，可按时使用", // no-cjk-keep: locale payload under test
                LocaleBundleText.text(BUNDLE, "notify.approved.body", "7", "12", "09:00", "10:30"));
    }

    @Test
    void rejectedNoticeCarriesTheReasonInOrder() {
        String body = LocaleBundleText.text(BUNDLE, "notify.rejected.body",
                "7", "12", "09:00", "10:30", "设备调试冲突");
        assertEquals("您预约的设备（设备号 7，预约号 12，时段 09:00–10:30）已被驳回，理由：设备调试冲突——请调整时段或换设备后重新预约", // no-cjk-keep: locale payload under test
                body);
        assertFalse(body.contains("{4}"), "reason placeholder must be substituted");
    }

    @Test
    void sweepNoticesKeepTheirOwnTitles() {
        assertEquals("设备预约已到期自动释放", LocaleBundleText.text(BUNDLE, "notify.expired.title")); // no-cjk-keep: locale payload under test
        assertEquals("设备预约超窗未审已失效", LocaleBundleText.text(BUNDLE, "notify.sweptPending.title")); // no-cjk-keep: locale payload under test
        assertEquals("您的设备预约（设备号 7，预约号 12，时段 09:00–10:30）时间窗已到期，系统自动释放了设备占用", // no-cjk-keep: locale payload under test
                LocaleBundleText.text(BUNDLE, "notify.expired.body", "7", "12", "09:00", "10:30"));
        assertEquals("您的设备预约（设备号 7，预约号 12，时段 09:00–10:30）超过时间窗仍未审批，系统已自动释放", // no-cjk-keep: locale payload under test
                LocaleBundleText.text(BUNDLE, "notify.sweptPending.body", "7", "12", "09:00", "10:30"));
    }

    @Test
    void identifiersAreNotGroupedAsNumbers() {
        String body = LocaleBundleText.text(BUNDLE, "notify.approved.body",
                "1234567", "8901234", "09:00", "10:30");
        assertFalse(body.contains("1,234,567"), "device id must stay verbatim");
        assertFalse(body.contains("{0}"), "device id placeholder must be substituted");
    }
}
