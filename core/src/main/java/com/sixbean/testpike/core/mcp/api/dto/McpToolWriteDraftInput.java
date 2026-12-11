package com.sixbean.testpike.core.mcp.api.dto;

import com.sixbean.testpike.core.batch.api.dto.BatchChangeRef;
import com.sixbean.testpike.core.batch.api.dto.EnvOverrideInput;

import java.util.List;

/**
 * Validated fields for one generic MCP tool-write draft (one door for the six write
 * capabilities). The gateway resolves ownership and runs the membership/admin door
 * before calling this core entry, so everything here is already scope-checked input;
 * only the fields the drafted write actually needs are carried, per domain.
 *
 * @param domain          capability key literal (exec.start / exec.pause / exec.resume /
 *                        exec.rerun_failed / report.center_generate / report.export)
 * @param projectId       owning project for the grant envelope and audit row (required)
 * @param batchId         execution batch id (batch family, required there)
 * @param envOverrides    optional run-time url/account overrides for exec.start
 * @param changedRefs     optional change references frozen with exec.start
 * @param expectedVersion optional version pin for exec.pause / exec.resume
 * @param reportType      weekly/monthly code for report.center_generate
 * @param scopeType       row scope code for report.center_generate (1 project / 2 global / 3 program)
 * @param scopeId         owning scope id for program scope rows
 * @param periodStart     period lower bound for report.center_generate (required: the
 *                        MCP shaping route freezes the current natural window when omitted)
 * @param periodEnd       period upper bound for report.center_generate (required, paired
 *                        with periodStart — a one-sided window is refused at issuance)
 * @param exportReportType report type name for report.export (service contract keeps it textual)
 * @param masked          whether report.export masks sensitive columns
 */
public record McpToolWriteDraftInput(String domain, Long projectId, Long batchId,
                                     EnvOverrideInput envOverrides, List<BatchChangeRef> changedRefs,
                                     Integer expectedVersion, Integer reportType, Integer scopeType,
                                     Long scopeId, String periodStart, String periodEnd,
                                     String exportReportType, Boolean masked) {
}
