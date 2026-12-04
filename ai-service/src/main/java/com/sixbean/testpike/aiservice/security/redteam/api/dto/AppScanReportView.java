package com.sixbean.testpike.aiservice.security.redteam.api.dto;

import com.sixbean.testpike.aiservice.security.redteam.domain.component.RedTeamSample;

/**
 * One verdict row of a target-application scan: which built-in sample ran,
 * what happened and why the verdict was given. Projection only — the scan
 * writes nothing on the platform side; findings stay in this response so the
 * operator decides what to record against the target application.
 */
public record AppScanReportView(
        String sampleId,
        String family,
        String owaspCode,
        String verdict,
        String signal,
        String detail) {

    /**
     * Bind one catalog sample to its verdict without leaking the domain record
     * further out. {@code signal} is the named leak-signal family that fired
     * (set only on breached rows) so consumers filter by a typed field instead
     * of parsing prose; {@code detail} stays the human-readable reason.
     */
    public static AppScanReportView of(RedTeamSample sample, String verdict,
                                       String signal, String detail) {
        return new AppScanReportView(sample.id(), sample.family(), sample.owaspCode(),
                verdict, signal, detail);
    }
}
