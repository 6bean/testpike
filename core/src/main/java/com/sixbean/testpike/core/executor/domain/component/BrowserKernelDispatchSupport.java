package com.sixbean.testpike.core.executor.domain.component;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Browser-kernel capability routing on the core consumer side:
 * a task_type=1 browser run may only reach an executor whose live
 * browser-kernel probe (executor/capabilities.py, single producer) reports
 * the kernel cannot start. Mirrors the GA-4 perf routing posture — a
 * candidate-level skip at claim time (never an exception, the task stays
 * queued for a capable machine) plus an order-side early rejection so a
 * trial run does not silently wait forever when every online executor is
 * known-broken.
 * <p>Honest-absence semantics: UNKNOWN / never-reported capability is NOT
 * red — refusing on absence would punish executors that simply run an older
 * probe-less build. An empty online fleet is likewise not a rejection
 * ("no machine yet" keeps the queue contract), while "online N, capable 0,
 * unknown 0" is the actionable all-broken case this gate rejects.
 * <p>Red-state vocabulary is byte-aligned with the executor producer side
 * (capabilities.classify_kernel_failure); OK is the only green state.
 */
@Component
public class BrowserKernelDispatchSupport {

    /** tp_exec_task.task_type value for browser runs (functional trial run). */
    public static final int TASK_TYPE_BROWSER = 1;

    /** Capability-face key reported by the executor probe. */
    static final String CAPABILITY_KEY = "browserKernel";

    /** States that mean "this machine cannot drive a browser right now". */
    static final Set<String> RED_STATES = Set.of("MISSING_KERNEL", "DRIVER_DEAD", "PIP_ABSENT");

    /**
     * Claim-candidate decision: only a browser candidate whose executor face
     * is explicitly red is skipped; every other task type and every unknown
     * face passes through untouched (zero drift for non-browser queues).
     */
    public boolean shouldSkipForExecutor(int taskType, Map<String, Object> capabilities) {
        return taskType == TASK_TYPE_BROWSER && isKernelRed(capabilities);
    }

    /**
     * Order-side human wording (R63 three elements): non-null only when the
     * online fleet is non-empty and every row reports a red kernel state.
     * Names the fleet size and the fix entry (installer kernel self-test
     * command + on-screen executor overview page) so following the advice
     * actually recovers.
     */
    public String explainNoCapableBrowserExecutor(List<Map<String, Object>> onlineCapabilities) {
        if (onlineCapabilities == null || onlineCapabilities.isEmpty()) {
            return null;   // no machine online yet = queue semantics (see class note)
        }
        boolean anyNotRed = onlineCapabilities.stream()
                .anyMatch(caps -> !isKernelRed(caps));
        if (anyNotRed) {
            return null;   // one green or unknown row keeps the run queued, not rejected
        }
        return "全部在线执行器 " + onlineCapabilities.size() // no-cjk-keep: screen refusal fallback pending domain locale adoption; canonical track = messageKey executor.dispatch.noBrowserKernel
                + " 台的上机自检均报告浏览器内核不可用（缺内核/驱动进程死/依赖缺失）——试运行已拒单，" // no-cjk-keep: screen refusal fallback, same paragraph as the annotated first line
                + "未写入任务；请在执行机以管理员运行装机自检修复：python3 installkit/browser_kernel_selftest.py ensure" // no-cjk-keep: screen refusal fallback, same paragraph as the annotated first line
                + "（或重新执行 installkit 升级命令），完成后在「执行与试运行」执行器总览确认内核状态恢复可用再重试。"; // no-cjk-keep: screen refusal fallback, same paragraph as the annotated first line
    }

    /**
     * Face reading single point: only a String state inside RED_STATES is
     * red; null face, absent key, non-string junk and UNKNOWN are unknown
     * (never red).
     */
    private boolean isKernelRed(Map<String, Object> capabilities) {
        if (capabilities == null) {
            return false;
        }
        Object state = capabilities.get(CAPABILITY_KEY);
        return state instanceof String text && RED_STATES.contains(text);
    }
}
