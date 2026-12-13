package com.sixbean.testpike.core.batch.domain.component;

import com.sixbean.testpike.common.util.TlsMode;
import com.sixbean.testpike.core.plans.api.dto.SkipItem;

import java.util.ArrayList;
import java.util.List;

/**
 * This common component handles batch-start preflight check classification, including status validation, flaky isolation skip, and human-readable skip phrases.
 * This is extracted from PlanServiceImpl.generateBatches; plan-generated batches and the user-facing /batches/{id}/start share the same source.
 * A red line prohibits copy-pasted duplicate logic.
 * <p>The extended semantics are as follows:
 * <ul>
 * <li>When flaky=1, skip unconditionally before status evaluation with reason='isolated (unstable)'.</li>
 * <li>When status≠3 (not review-approved), apply the testpike.batch.unevaluated-mode setting: skip=skip.
 * The reason is 'status mismatch', or block mode rejects the entire start (only this case is blocked; flaky never blocks in any mode).</li>
 * <li>When status=3 and not isolated, enter the execution queue.</li>
 * <li>The two exit-plan safety gates (insecure TLS, mock-bound members) are unconditional
 * behaviour after the R87-A switch retirement: system config can no longer widen them.</li>
 * </ul>
 *
 */
public final class BatchPrecheckSupport {

    /** This is the configuration key for the handling mode of not-review-approved cases (skip default / block). */
    public static final String CFG_UNEVALUATED_MODE = "testpike.batch.unevaluated-mode";
    /** This denotes case status=review-approved according to the state machine. */
    public static final int CASE_APPROVED = 3;
    /** This is the reason for flaky isolation skip (same wording as the plan-generated batch list; frontend direct access and report wording share the same source). */
    public static final String FLAKY_SKIP_REASON = "已隔离（不稳定）";

    private BatchPrecheckSupport() {
    }

    /**
     * This classifies each case: flaky first, then review-approved, then status mismatch.
     *
     * @param rows denotes preflight decision rows (loaded in batch by the caller; N+1 prohibited).
     * @param mode denotes the unevaluated-mode configuration value (null is treated as skip).
     */
    public static BatchPrecheckResult classify(List<BatchPrecheckRow> rows, String mode) {
        List<Long> approved = new ArrayList<>();
        List<SkipItem> skips = new ArrayList<>();
        for (BatchPrecheckRow r : rows) {
            if (r.flaky() == 1) {
                skips.add(new SkipItem(r.caseId(), r.caseNo(), r.title(), r.status(),
                        FLAKY_SKIP_REASON));
            } else if (r.status() == CASE_APPROVED) {
                approved.add(r.caseId());
            } else {
                skips.add(new SkipItem(r.caseId(), r.caseNo(), r.title(), r.status()));
            }
        }
        List<SkipItem> unevaluated = skips.stream()
                .filter(s -> !FLAKY_SKIP_REASON.equals(s.reason())).toList();
        List<SkipItem> flaky = skips.stream()
                .filter(s -> FLAKY_SKIP_REASON.equals(s.reason())).toList();
        boolean blocked = !unevaluated.isEmpty() && "block".equalsIgnoreCase(mode);
        return new BatchPrecheckResult(approved, skips, unevaluated, flaky, blocked);
    }

    /**
     * This builds the human-readable phrase for the skip list (message concatenation; status mismatch and flaky isolation share the same logic).
     *
     * @param items denotes skipped items of this category (nullable).
     * @param label denotes the human-readable category (for example, 'not-review-approved cases').
     * @return returns ', skipped N {label} items (title1, title2, ...)' or an empty string when nothing is skipped.
     */
    public static String skipPhrase(List<SkipItem> items, String label) {
        if (items == null || items.isEmpty()) {
            return "";
        }
        String titles = items.stream().limit(3).map(SkipItem::title)
                .collect(java.util.stream.Collectors.joining("」「"));
        return "，跳过 " + items.size() + " 条" + label + "（「" + titles
                + (items.size() > 3 ? "」等" : "」") + "）";
    }

    /** This is the human-readable message for rejecting start in block mode (name the first 3 titles). */
    public static String blockMessage(List<SkipItem> unevaluatedSkips) {
        String titles = unevaluatedSkips.stream().limit(3)
                .map(SkipItem::title).collect(java.util.stream.Collectors.joining("」「"));
        return "存在 " + unevaluatedSkips.size() + " 条未通过评审用例（「" + titles
                + (unevaluatedSkips.size() > 3 ? "」等" : "」")
                + "），已配置为阻止模式，请先完成用例评审或在系统配置调整未通过评审用例处理模式";
    }

    /**
     * This is the unconditional decision that blocks insecure execution in exit plans.
     * <p>R87-A retirement: the former tls.exit-plan.reject-insecure switch is gone —
     * exit evidence must never run over a certificate-skipping environment, so the
     * gate is fixed on and no hot config can widen it.
     * This blocks only the insecure tier (normalized via {@link TlsMode#fromRaw};
     * invalid tier values are conservatively normalized to strict and not blocked).
     *
     * @param envTlsMode denotes the raw TLS tier value for the batch execution environment (mode in the tls section of config_json).
     */
    public static boolean rejectInsecureTls(String envTlsMode) {
        return TlsMode.fromRaw(envTlsMode) == TlsMode.INSECURE;
    }

    /** This is the human-readable message for insecure rejection (name the environment, tier source and the fix path; avoid throwing raw jargon). */
    public static String insecureBlockMessage(String envName) {
        return "执行环境「" + envName + "」配置为跳过证书校验（insecure）模式，" // no-cjk-keep: on-screen refusal copy
                + "准出批次禁止使用跳过证书校验的执行环境，该批次不能启动；" // no-cjk-keep: on-screen refusal copy
                + "请为该环境配置可信 CA（custom_ca）或改用 strict 档"; // no-cjk-keep: on-screen refusal copy
    }

    /**
     * Decide whether a batch launch is blocked by the exit-plan mock ban.
     * <p>R87-A retirement: the former mock.exit-plan.forbid switch is gone —
     * simulated traffic may never masquerade as real-integration exit evidence,
     * so the ban is fixed on (same honesty chain D2 as the insecure-TLS gate).
     * A batch whose live members carry no mock space launches untouched.
     *
     * @param mockBoundCount live batch members that declare a mock space (0 = no mock usage)
     */
    public static boolean rejectMockBoundCases(int mockBoundCount) {
        return mockBoundCount > 0;
    }

    /** Plain-word rejection message: names the count, the reason and the fix path (no dead-switch reference after the retirement). */
    public static String mockBoundBlockMessage(int mockBoundCount) {
        return "批次内有 " + mockBoundCount + " 条用例声明了 Mock 仿真空间，" // no-cjk-keep: on-screen refusal copy
                + "仿真通过不得充当真实链路准出证据，该批次不能启动；" // no-cjk-keep: on-screen refusal copy
                + "请在真实集成环境另跑（解除用例的 Mock 绑定）"; // no-cjk-keep: on-screen refusal copy
    }
}
