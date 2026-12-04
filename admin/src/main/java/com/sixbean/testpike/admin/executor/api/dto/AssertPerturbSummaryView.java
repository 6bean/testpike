package com.sixbean.testpike.admin.executor.api.dto;

/**
 * Admin mirror of the core per-case assertion-kill-rate aggregation
 * (assertion-validity mutation channel, task face assert-perturb).
 *
 * <p>Counts arrive verbatim from the probe ledger: {@code applied} probes
 * actually rewrote the response, {@code killed} = applied probes whose
 * assertion flipped red, {@code invalid} = applied probes the case still
 * passed. Unprobed cases stay absent from the list so each display face
 * renders the honest "not probed" empty state.
 *
 * @param caseId   case the aggregation belongs to
 * @param applied  probes whose perturbation took effect
 * @param killed   applied probes that turned the assertion red
 * @param invalid  applied probes the assertion failed to notice
 */
public record AssertPerturbSummaryView(Long caseId, int applied, int killed, int invalid) {

    /**
     * Single derived kill rate for every display face: killed / applied.
     * Null on a zero denominator on purpose — absence of evidence must
     * not render as 0%. Annotated so the bridge output carries the rate the
     * case-detail and coverage faces read (record components alone would
     * drop this derived accessor from the JSON body).
     */
    @com.fasterxml.jackson.annotation.JsonProperty("killRate")
    public Double killRate() {
        return applied > 0 ? (double) killed / applied : null;
    }
}
