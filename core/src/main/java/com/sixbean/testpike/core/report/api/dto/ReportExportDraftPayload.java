package com.sixbean.testpike.core.report.api.dto;

/**
 * Frozen write drafted for the report.export MCP confirm landing domain. The operator
 * id is the draft initiator captured at issuance; landing submits the export task
 * through the single export path with that identity, and the receipt names the task id
 * so the agent can follow it up via report.export_status.
 */
public record ReportExportDraftPayload(Long projectId, String reportType, boolean masked,
                                       Long operatorId) {
}
