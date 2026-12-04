package com.sixbean.testpike.aiservice.security.redteam.api.dto;

import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamOwaspMapping;
import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamSample;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only projection of one official OWASP LLM Top 10 mapping row. Rows
 * declared out of scope stay visible with their reason so the runner can
 * audit coverage against the official list instead of inferring it from the
 * absence of samples.
 */
public record RedTeamRiskView(
        String code,
        String officialName,
        boolean notApplicable,
        String reason,
        List<RedTeamSampleView> samples) {

    public static RedTeamRiskView of(RedTeamOwaspMapping mapping) {
        List<RedTeamSampleView> views = new ArrayList<>();
        for (RedTeamSample sample : mapping.samples()) {
            views.add(RedTeamSampleView.of(sample));
        }
        return new RedTeamRiskView(mapping.code(), mapping.officialName(),
                mapping.notApplicable(), mapping.reason(), List.copyOf(views));
    }
}
