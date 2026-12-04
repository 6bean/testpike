package com.sixbean.testpike.core.executor.domain.component;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Browser run dispatch gate: a browser trial run must never be handed to an
 * executor whose live browser-kernel probe says the kernel cannot start
 * (MISSING_KERNEL / DRIVER_DEAD / PIP_ABSENT), while honest absence
 * (UNKNOWN / never reported) must keep queue semantics untouched — absence
 * is never read as red. The order side rejects only when the online fleet is
 * non-empty and every row reports a red state (the actionable case); an
 * empty fleet keeps the "run starts when a node comes" contract.
 */
class BrowserKernelDispatchGateTest {

    private final BrowserKernelDispatchSupport support = new BrowserKernelDispatchSupport();

    @Test
    void nonBrowserTaskNeverSkipsEvenWhenKernelStateIsRed() {
        for (int taskType : new int[]{2, 3, 4, 5, 6}) {
            assertFalse(support.shouldSkipForExecutor(taskType, Map.of("browserKernel", "DRIVER_DEAD")),
                    "task type " + taskType + " must not ride the browser kernel gate");
        }
    }

    @Test
    void browserTaskSkipsForEveryRedKernelState() {
        for (String red : List.of("MISSING_KERNEL", "DRIVER_DEAD", "PIP_ABSENT")) {
            assertTrue(support.shouldSkipForExecutor(1, Map.of("browserKernel", red)),
                    red + " must keep the browser candidate queued on this executor");
        }
    }

    @Test
    void browserTaskPassesWhenKernelReportsOk() {
        assertFalse(support.shouldSkipForExecutor(1, Map.of("browserKernel", "OK")));
    }

    @Test
    void missingOrUnknownKernelFaceIsNeverReadAsRed() {
        assertFalse(support.shouldSkipForExecutor(1, null));
        assertFalse(support.shouldSkipForExecutor(1, Map.of()));
        assertFalse(support.shouldSkipForExecutor(1, Map.of("browserKernel", "UNKNOWN")));
        assertFalse(support.shouldSkipForExecutor(1, Map.of("browserKernel", 42)));
    }

    @Test
    void orderRejectsOnlyWhenEveryOnlineExecutorIsRed() {
        String reason = support.explainNoCapableBrowserExecutor(List.of(
                Map.of("browserKernel", "MISSING_KERNEL"),
                Map.of("browserKernel", "DRIVER_DEAD")));
        assertNotNull(reason, "all-red online fleet must reject the order with a human reason");
        assertTrue(reason.contains("2"), "reason must name the online fleet size");
        assertTrue(reason.contains("browser_kernel_selftest.py"),
                "reason must name the fix entry path literal");
    }

    @Test
    void orderPassesForEmptyFleetOkRowsAndUnknownRows() {
        assertNull(support.explainNoCapableBrowserExecutor(List.of()));
        assertNull(support.explainNoCapableBrowserExecutor(null));
        assertNull(support.explainNoCapableBrowserExecutor(List.of(Map.of("browserKernel", "OK"))));
        assertNull(support.explainNoCapableBrowserExecutor(List.of(
                Map.of("browserKernel", "DRIVER_DEAD"),
                Map.of("browserKernel", "UNKNOWN"))),
                "one unknown row keeps queue semantics (absence is not red)");
        assertNull(support.explainNoCapableBrowserExecutor(List.of(
                Map.of("browserKernel", "DRIVER_DEAD"),
                Map.of())),
                "a row that never reported the face is unknown, not red");
    }
}
