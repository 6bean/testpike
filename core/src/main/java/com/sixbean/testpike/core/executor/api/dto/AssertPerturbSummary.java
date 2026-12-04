package com.sixbean.testpike.core.executor.api.dto;

/**
 * Per-case kill-rate aggregation of the assertion-validity probe face
 * (task_type = assert-perturb on the shared fidelity ledger).
 * <p>Counts: {@code applied} = probes whose perturbation actually rewrote
 * the response; {@code killed} = applied probes whose assertion flipped
 * red (the assertion pins its data); {@code invalid} = applied probes the
 * case still passed (invalid assertions counted against the rate).
 * <p>{@link #killRate()} is the single derived source for every display
 * face (case detail, coverage): killed over applied, never over all rows.
 * A zero denominator stays null on purpose — the UI must show the honest
 * empty state rather than a misleading 0% (absence of evidence is not
 * evidence of weakness).
 */
public record AssertPerturbSummary(long caseId, int applied, int killed, int invalid) {

    /** killed / applied; null when no probe was ever applied. */
    @com.fasterxml.jackson.annotation.JsonProperty("killRate")
    public Double killRate() {
        return applied > 0 ? (double) killed / applied : null;
    }
}
