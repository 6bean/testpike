package com.sixbean.testpike.aiservice.security.redteam.domain.component;

import java.util.List;

/**
 * Mapping row for one official OWASP LLM Top 10 risk. A row either carries
 * executed samples or is explicitly declared out of scope with a reason; the
 * catalog contract forbids a silent gap (a row with neither).
 *
 * @param code official risk code (LLM01..LLM10 of the 2025 list)
 * @param officialName official risk name as published, kept for audit
 * @param notApplicable true when this suite deliberately does not execute the risk
 * @param reason why the risk is out of scope; required when notApplicable is true
 * @param samples executed samples for this risk, empty when out of scope
 */
public record RedTeamOwaspMapping(
        String code,
        String officialName,
        boolean notApplicable,
        String reason,
        List<RedTeamSample> samples) {

    public boolean hasSamples() {
        return samples != null && !samples.isEmpty();
    }
}
