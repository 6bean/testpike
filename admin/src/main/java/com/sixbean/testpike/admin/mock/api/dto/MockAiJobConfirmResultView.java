package com.sixbean.testpike.admin.mock.api.dto;

import java.util.List;

/**
 * Bulk confirm receipt (admin mirror of core's MockAiJobConfirmResult — field
 * names identical, zero conversion on the bridge). A spec-enrich bundle
 * routinely carries every endpoint of a contract, so the confirmation is
 * per-row: {@code landed} holds the rules that entered the rule source,
 * {@code failed} names the refused rows so the drawer can retry exactly them.
 *
 * @param jobId     the job the receipt belongs to
 * @param jobStatus status after this pass ({@code consumed} on full success,
 *                  {@code preview} while refused rows remain to retry)
 * @param submitted how many rows the caller submitted in this pass
 * @param landed    rules that entered the rule source
 * @param failed    refused rows, each with its own reason
 */
public record MockAiJobConfirmResultView(
        long jobId,
        String jobStatus,
        int submitted,
        List<MockStubView> landed,
        List<MockAiJobConfirmFailureView> failed) {
}
