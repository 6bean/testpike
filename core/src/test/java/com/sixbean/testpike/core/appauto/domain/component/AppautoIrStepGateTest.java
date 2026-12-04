package com.sixbean.testpike.core.appauto.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.UiActionContract;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Refusal contract of the IR step gate. Every refusal must carry a stable
 * message key plus the positional values the locale sentence interpolates, and
 * the backend fallback sentence must stay plain ASCII English so an
 * un-keyed client never shows Chinese from the service side.
 */
class AppautoIrStepGateTest {

    private final AppautoIrStepGate gate = new AppautoIrStepGate();

    @Test
    void stepWithoutActionNameIsRefusedWithKey() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> gate.checkStep(Map.of("target", Map.of("text", "login")), List.of("tap"), 3));

        assertEquals(BizErrorCode.VALIDATION_ERROR, ex.getCode());
        assertEquals("appauto.irStep.err.actionMissing", ex.getMessageKey());
        assertArrayEquals(new Object[]{3}, ex.getParams());
        assertAsciiOnly(ex.getMessage());
    }

    @Test
    void nonAppActionIsRefusedWithKey() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> gate.checkStep(Map.of("action", "browser.open"), List.of("tap"), 2));

        assertEquals("appauto.irStep.err.actionNotApp", ex.getMessageKey());
        assertArrayEquals(new Object[]{2, "browser.open"}, ex.getParams());
        assertAsciiOnly(ex.getMessage());
    }

    @Test
    void actionOutsideVerbBaselineIsRefusedWithKey() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> gate.checkStep(Map.of("action", "app.fly_to_moon"), List.of("tap"), 4));

        assertEquals("appauto.irStep.err.actionViolated", ex.getMessageKey());
        Object[] params = ex.getParams();
        assertEquals(4, params.length);
        assertEquals(4, params[0]);
        assertEquals("app.fly_to_moon", params[1]);
        assertEquals(UiActionContract.IR_VERBS.size(), params[2]);
        assertAsciiOnly(ex.getMessage());
    }

    @Test
    void actionOutsideEngineBitmapIsRefusedWithKey() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> gate.checkStep(Map.of("action", "app.tap"), List.of("swipe", "launch"), 1));

        assertEquals("appauto.irStep.err.actionUnsupported", ex.getMessageKey());
        assertArrayEquals(new Object[]{1, "app.tap"}, ex.getParams());
        assertAsciiOnly(ex.getMessage());
    }

    @Test
    void baselineActionInsideEngineBitmapPasses() {
        assertDoesNotThrow(() -> gate.checkStep(Map.of("action", "app.tap"), List.of("tap"), 1));
        assertDoesNotThrow(() -> gate.checkStep(Map.of("action", "app.launch"), List.of("launch"), 2));
    }

    private static void assertAsciiOnly(String message) {
        assertFalse(message.chars().anyMatch(c -> c > 0x7e),
                "the backend fallback sentence must stay ASCII English: " + message);
    }
}
