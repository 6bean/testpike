package com.sixbean.testpike.core.reportcenter.api.dto;

/**
 * Frozen write drafted for the report.center_generate MCP confirm landing domain.
 * The operator id is the draft initiator captured at issuance; landing replays it
 * verbatim into the single generate path so the row keeps the drafter's identity
 * while the confirmation audit keeps the confirmer's.
 */
public record ReportCenterDraftPayload(Integer reportType, Integer scopeType, Long scopeId,
                                       String periodStart, String periodEnd, Long operatorId) {
}
