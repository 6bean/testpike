package com.sixbean.testpike.core.mcp.api.dto;

import com.sixbean.testpike.core.batch.api.dto.BatchChangeRef;
import com.sixbean.testpike.core.batch.api.dto.EnvOverrideInput;

import java.util.List;

/**
 * Validated fields for one generic MCP tool-write draft (one door for the catalogued
 * write capabilities). The gateway resolves ownership and runs the membership/admin door
 * before calling this core entry, so everything here is already scope-checked input;
 * only the fields the drafted write actually needs are carried, per domain.
 *
 * @param domain          capability key literal (exec.* / report.* family plus the
 *                        V878 api.request_save / api.run_now / api.run_rejudge /
 *                        api.runset_closure_run / perf.scenario_save / perf.run_start)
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
                                     String exportReportType, Boolean masked,
                                     Long collectionId, Long requestId, Long runId,
                                     Long scenarioId, Long envId, String subjectName,
                                     String method, String urlPath, String headersJson,
                                     String bodyText, String authJson, String assertionsJson,
                                     String preconditionJson, String loopJson, String protocol,
                                     String interruptionMode, String pressureModel,
                                     java.util.Map<String, Integer> pressureConfig,
                                     String loginStrategy,
                                     List<java.util.Map<String, Object>> steps,
                                     java.util.Map<String, Double> slaJson,
                                     String isolationMode, Long datasetId, String engine) {

    /** Legacy thirteen-component form: the pre-V878 write channels, new knobs absent. */
    public McpToolWriteDraftInput(String domain, Long projectId, Long batchId,
                                  EnvOverrideInput envOverrides,
                                  List<BatchChangeRef> changedRefs, Integer expectedVersion,
                                  Integer reportType, Integer scopeType, Long scopeId,
                                  String periodStart, String periodEnd, String exportReportType,
                                  Boolean masked) {
        this(domain, projectId, batchId, envOverrides, changedRefs, expectedVersion, reportType,
                scopeType, scopeId, periodStart, periodEnd, exportReportType, masked,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null);
    }
}
