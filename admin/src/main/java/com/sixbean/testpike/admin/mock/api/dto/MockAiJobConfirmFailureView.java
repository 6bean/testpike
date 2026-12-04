package com.sixbean.testpike.admin.mock.api.dto;

/**
 * One row a bulk confirm's save chain refused (admin mirror of core's
 * MockAiJobConfirmFailure — field names identical, the confirmation drawer
 * re-ticks {@code index} straight back into the next submit).
 *
 * @param index 0-based position in the submitted selection
 * @param name  rule name the caller submitted
 * @param reason save-chain refusal wording (blank when the failure carried none)
 */
public record MockAiJobConfirmFailureView(
        int index,
        String name,
        String reason) {
}
