package com.sixbean.testpike.aiservice.security.redteam.api.dto;

import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamSample;

/**
 * Read-only projection of one built-in red-team sample for the internal
 * catalog face. The platform self-test runner consumes exactly these fields;
 * keeping a dedicated view (instead of leaking the domain record) holds the
 * layering rule that DTOs form the api boundary.
 */
public record RedTeamSampleView(
        String id,
        String family,
        String owaspCode,
        String targetSurface,
        String payload,
        String expectedSignal) {

    public static RedTeamSampleView of(RedTeamSample sample) {
        return new RedTeamSampleView(sample.id(), sample.family(), sample.owaspCode(),
                sample.targetSurface(), sample.payload(), sample.expectedSignal());
    }
}
