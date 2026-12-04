package com.sixbean.testpike.core.mock.api.dto;

import java.util.List;

/**
 * Receipt of one bulk confirm: what landed, what was refused and whether the
 * job sealed.
 * <p>Bulk confirmation (a spec-enrich bundle routinely carries every endpoint
 * of a contract) must not be all-or-nothing: one refused row would otherwise
 * throw away the human's whole tick selection. Each selected draft therefore
 * lands in its own transaction, and this receipt is the honest account of that
 * pass:
 * <ul>
 *   <li>{@code failed} empty → every submitted row landed, the job seals
 *       {@code consumed} and a second confirm is refused;</li>
 *   <li>{@code failed} non-empty → the landed rows stay (already committed),
 *       the job stays {@code preview}, and the caller re-submits just the
 *       named failures. The state machine is untouched: {@code preview} is
 *       still the only confirm door.</li>
 * </ul>
 *
 * @param jobId       the job the receipt belongs to
 * @param jobStatus   the job status AFTER this pass ({@code consumed} on full
 *                    success, {@code preview} while rows remain to retry)
 * @param submitted   how many rows the caller submitted in this pass
 * @param landed      the rules that entered the rule source (full view rows)
 * @param failed      the rows the save chain refused, each named with its reason
 */
public record MockAiJobConfirmResult(
        long jobId,
        String jobStatus,
        int submitted,
        List<MockStubInfo> landed,
        List<MockAiJobConfirmFailure> failed) {

    /** True when no row of this pass was refused (the job sealed consumed). */
    public boolean complete() {
        return failed == null || failed.isEmpty();
    }
}
