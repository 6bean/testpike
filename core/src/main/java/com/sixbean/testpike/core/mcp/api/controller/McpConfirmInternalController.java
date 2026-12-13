package com.sixbean.testpike.core.mcp.api.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apitest.api.dto.ApiClosureRunDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.ApiRejudgeDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunDraftPayload;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import com.sixbean.testpike.core.batch.api.dto.BatchDraftPayload;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmDecisionInput;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmGrantTicket;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmOutcome;
import com.sixbean.testpike.core.mcp.api.dto.McpScriptWritebackDraftInput;
import com.sixbean.testpike.core.mcp.api.dto.McpToolWriteDraftInput;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteScopeAdminDoor;
import com.sixbean.testpike.core.mcp.domain.service.McpConfirmSettlementService;
import com.sixbean.testpike.core.report.api.dto.ReportExportDraftPayload;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportCenterDraftPayload;
import com.sixbean.testpike.core.script.api.dto.ScriptWritebackEvidence;
import com.sixbean.testpike.core.script.api.dto.ScriptWritebackInput;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.text.MessageFormat;
import java.util.ResourceBundle;
import java.util.Set;

/**
 * Internal doors for the MCP in-session confirmation loop .
 * <p>Thin by design: request shaping and the landing-domain identity live here, every
 * security and settle decision delegates to the single settlement service. The script
 * domain assembles its payload in exactly the shape the landing handler re-reads, so
 * an accepted draft runs the one write-back path with no second route.
 */
@RestController
@RequestMapping("/internal/mcp-confirm")
public class McpConfirmInternalController {

    /** Landing registry key of the script write-back domain (matches the MCP tool name). */
    static final String DOMAIN_SCRIPT_WRITEBACK = "script.writeback";

    private final McpConfirmSettlementService settlementService;
    private final ObjectMapper objectMapper;
    private final McpToolWriteScopeAdminDoor toolWriteScopeDoor;

    public McpConfirmInternalController(McpConfirmSettlementService settlementService,
                                        ObjectMapper objectMapper,
                                        McpToolWriteScopeAdminDoor toolWriteScopeDoor) {
        this.settlementService = settlementService;
        this.objectMapper = objectMapper;
        this.toolWriteScopeDoor = toolWriteScopeDoor;
    }

    @PostMapping("/drafts/script-writeback")
    public Response<McpConfirmGrantTicket> draftScriptWriteback(
            @RequestBody McpScriptWritebackDraftInput input) {
        Long operator = OperatorContext.currentOperatorId();
        ScriptWritebackInput writeback = new ScriptWritebackInput(input.caseId(),
                input.schemaVersion(), input.actionJson(), input.evidence(),
                input.expectedVersion(), operator);
        return Response.builderSuccess(settlementService.issueGrant(
                DOMAIN_SCRIPT_WRITEBACK, serialize(writeback), summaryOf(input),
                input.projectId(), operator));
    }

    /** Landing registry keys of the twelve tool-write domains (single source class). */
    static final Set<String> TOOL_WRITE_DOMAINS =
            com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains.ALL;

    private static final String WRITE_BUNDLE = "locales.mcp-tool-write";

    /**
     * Generic draft door for the twelve tool-write capabilities: validates the domain,
     * assembles the typed payload the landing handler will re-read verbatim (freezing
     * the draft initiator inside it) and the three-part digest, then delegates to the
     * single settlement service. No write happens here.
     */
    @PostMapping("/drafts/tool-write")
    public Response<McpConfirmGrantTicket> draftToolWrite(@RequestBody McpToolWriteDraftInput input) {
        Long operator = OperatorContext.currentOperatorId();
        String domain = input.domain() == null ? "" : input.domain().trim();
        if (!TOOL_WRITE_DOMAINS.contains(domain)) {
            throw new ServiceException("Tool-write draft domain \"" + domain + "\" is not a registered"
                    + " write channel - only catalogued write capabilities settle through"
                    + " \"mcp.review.confirm\"; check the capability name in the tool selection"
                    + " dialog and submit again", BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("mcp.confirm.tool_write_domain_unsupported", domain);
        }
        if (input.projectId() == null) {
            throw missingWriteFields(domain, "projectId");
        }
        Object payload;
        String digest;
        switch (domain) {
            case "exec.start" -> {
                requireBatchId(domain, input);
                payload = new BatchDraftPayload(input.batchId(), input.envOverrides(),
                        input.changedRefs(), null, operator);
                digest = text("digest.exec.start", String.valueOf(input.batchId()),
                        input.envOverrides() == null ? "" : text("note.exec.start.env"));
            }
            case "exec.pause", "exec.resume" -> {
                requireBatchId(domain, input);
                payload = new BatchDraftPayload(input.batchId(), null, null,
                        input.expectedVersion(), operator);
                String changeNote = versionNote(input.expectedVersion());
                digest = text("digest." + domain, String.valueOf(input.batchId()), changeNote);
            }
            case "exec.rerun_failed" -> {
                requireBatchId(domain, input);
                payload = new BatchDraftPayload(input.batchId(), null, null, null, operator);
                digest = text("digest.exec.rerun_failed", String.valueOf(input.batchId()));
            }
            case "report.center_generate" -> {
                if (input.reportType() == null || input.scopeType() == null) {
                    throw missingWriteFields(domain, input.reportType() == null ? "reportType" : "scopeType");
                }
                if (input.scopeType() == 3 && input.scopeId() == null) {
                    throw missingWriteFields(domain, "scopeId");
                }
                toolWriteScopeDoor.assertDraftAllowed(input.scopeType(), operator);
                // The generate service requires both period bounds; issuing a digest that
                // promises a "default period" the landing then refuses is a false door, so
                // the generic entry (reachable beyond the MCP shaping route) refuses here too.
                if (isBlank(input.periodStart()) || isBlank(input.periodEnd())) {
                    throw missingWriteFields(domain,
                            isBlank(input.periodStart()) ? "periodStart" : "periodEnd");
                }
                payload = new ReportCenterDraftPayload(input.reportType(), input.scopeType(),
                        input.scopeId(), input.periodStart(), input.periodEnd(), operator);
                digest = text("digest.report.center_generate", reportTypeLabel(input.reportType()),
                        scopeLabel(input.scopeType()),
                        text("note.report.period.bounded", input.periodStart(), input.periodEnd()));
            }
            case "api.request_save" -> {
                requireField(domain, input.collectionId(), "collectionId");
                requireField(domain, input.subjectName(), "subjectName");
                requireField(domain, input.method(), "method");
                requireField(domain, input.urlPath(), "urlPath");
                payload = new ApiRequestDraftPayload(input.collectionId(), input.subjectName(),
                        input.method(), input.urlPath(), input.headersJson(), input.bodyText(),
                        input.authJson(), input.assertionsJson(), input.preconditionJson(),
                        input.loopJson(), input.protocol(), operator);
                digest = text("digest.api.request_save", input.subjectName(),
                        String.valueOf(input.collectionId()), input.method(), input.urlPath());
            }
            case "api.run_now" -> {
                requireField(domain, input.requestId(), "requestId");
                payload = new ApiRunDraftPayload(input.requestId(), input.envId(), operator);
                digest = text("digest.api.run_now", String.valueOf(input.requestId()),
                        input.envId() == null ? text("note.api.run.env.default")
                                : text("note.api.run.env", String.valueOf(input.envId())));
            }
            case "api.run_rejudge" -> {
                requireField(domain, input.runId(), "runId");
                payload = new ApiRejudgeDraftPayload(input.runId(), input.assertionsJson(),
                        operator);
                digest = text("digest.api.run_rejudge", String.valueOf(input.runId()),
                        isBlank(input.assertionsJson()) ? text("note.api.rejudge.rules.stored")
                                : text("note.api.rejudge.rules.supplied"));
            }
            case "api.runset_closure_run" -> {
                requireField(domain, input.collectionId(), "collectionId");
                payload = new ApiClosureRunDraftPayload(input.collectionId(), input.envId(),
                        input.subjectName(), input.interruptionMode(), input.requestId(),
                        operator);
                digest = text("digest.api.runset_closure_run",
                        String.valueOf(input.collectionId()),
                        input.requestId() == null ? text("note.api.closure.full")
                                : text("note.api.closure.from",
                                        String.valueOf(input.requestId())));
            }
            case "perf.scenario_save" -> {
                requireField(domain, input.subjectName(), "subjectName");
                payload = new com.sixbean.testpike.core.perf.api.dto.PerfScenarioDraftPayload(
                        input.projectId(), input.subjectName(), input.envId(),
                        input.pressureModel(), input.pressureConfig(), input.loginStrategy(),
                        input.steps(), input.slaJson(), input.isolationMode(),
                        input.datasetId(), input.engine(), operator);
                digest = text("digest.perf.scenario_save", input.subjectName(),
                        String.valueOf(input.projectId()));
            }
            case "perf.run_start" -> {
                requireField(domain, input.scenarioId(), "scenarioId");
                payload = new com.sixbean.testpike.core.perf.api.dto.PerfRunStartDraftPayload(
                        input.projectId(), input.scenarioId(), input.envId(), operator);
                digest = text("digest.perf.run_start", String.valueOf(input.scenarioId()),
                        input.envId() == null ? text("note.perf.run.env.default")
                                : text("note.perf.run.env", String.valueOf(input.envId())));
            }
            default -> {
                payload = new ReportExportDraftPayload(input.projectId(), input.exportReportType(),
                        Boolean.TRUE.equals(input.masked()), operator);
                digest = text("digest.report.export", String.valueOf(input.projectId()),
                        Boolean.TRUE.equals(input.masked())
                                ? text("note.report.export.masked.on") : text("note.report.export.masked.off"),
                        input.exportReportType() == null || input.exportReportType().isBlank()
                                ? text("note.report.export.type.default")
                                : text("note.report.export.type", input.exportReportType()));
            }
        }
        return Response.builderSuccess(settlementService.issueGrant(
                domain, serializeWrite(payload), digest, input.projectId(), operator));
    }

    @PostMapping("/confirm")
    public Response<McpConfirmOutcome> confirm(@RequestBody McpConfirmDecisionInput input) {
        return Response.builderSuccess(settlementService.confirm(input.confirmRef(),
                input.decision(), input.reason(), OperatorContext.currentOperatorId()));
    }

    private String serialize(ScriptWritebackInput writeback) {
        try {
            return objectMapper.writeValueAsString(writeback);
        } catch (JsonProcessingException ex) {
            throw new ServiceException("脚本写回草案无法登记（载荷序列化失败），未产生任何变更：请按「工具勾选」弹窗中该工具的说明修正载荷后重新发起（示例：steps 传数组、caseId 传数字 ID）",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("mcp.confirm.draft_payload_invalid");
        }
    }

    /** Three-part plain-language digest for the conversation (11-16 ruling, experience
     *  detail 4): touched object / change points / blast radius. Never dumps the
     *  payload json — an external agent renders this text back to the user. */
    private static String summaryOf(McpScriptWritebackDraftInput input) {
        StringBuilder digest = new StringBuilder();
        digest.append("动什么：用例 #").append(input.caseId()).append(" 的自动化脚本。");
        digest.append("变更点：站外脚本将作为新版本写入");
        if (input.expectedVersion() != null) {
            digest.append("，期望基于版本 ").append(input.expectedVersion())
                  .append("（用例当前版本已变化时会被拒绝并提示重新获取）");
        } else {
            digest.append("，未指定期望版本（不做版本比对）");
        }
        ScriptWritebackEvidence evidence = input.evidence();
        if (evidence == null) {
            digest.append("；未附证据包，按站外自报分级。");
        } else {
            digest.append("；附证据包（跑于 ").append(evidence.ranAt())
                  .append("，通过 ").append(evidence.passed())
                  .append(" / 失败 ").append(evidence.failed())
                  .append("），按站外实证分级。");
        }
        digest.append("影响面：接受后脚本作为新版本落库、用例转「待评审」；"
                + "拒绝则草案作废、零变更；未在有效期内确认时草案自动失效。");
        return digest.toString();
    }

    private static void requireBatchId(String domain, McpToolWriteDraftInput input) {
        if (input.batchId() == null) {
            throw missingWriteFields(domain, "batchId");
        }
    }

    /** Generic required-field door for the V878 channels (same refusal shape as batch). */
    private static void requireField(String domain, Object value, String field) {
        if (value == null || String.valueOf(value).isBlank()) {
            throw missingWriteFields(domain, field);
        }
    }

    private static ServiceException missingWriteFields(String domain, String field) {
        return new ServiceException("Tool-write draft for \"" + domain + "\" is missing the"
                + " required field " + field + " - please refill the parameter in the tool"
                + " selection"
                + " dialog and submit the draft again", BizErrorCode.VALIDATION_ERROR)
                .withMessageKey("mcp.confirm.tool_write_fields_missing", domain, field);
    }

    private static String versionNote(Integer expectedVersion) {
        return expectedVersion == null ? text("note.exec.version.unpinned")
                : text("note.exec.version.expected", String.valueOf(expectedVersion));
    }

    private static String reportTypeLabel(Integer reportType) {
        return reportType != null && reportType == 2 ? text("note.report.type.monthly")
                : text("note.report.type.weekly");
    }

    private static String scopeLabel(Integer scopeType) {
        if (scopeType != null && scopeType == 2) {
            return text("note.report.scope.global");
        }
        return scopeType != null && scopeType == 3
                ? text("note.report.scope.program") : text("note.report.scope.project");
    }

    private static boolean isBlank(String raw) {
        return raw == null || raw.isBlank();
    }

    private String serializeWrite(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new ServiceException("Tool-write draft could not be registered (payload"
                    + " serialization failed), nothing changed: please check the payload shape"
                    + " against the tool description and submit again",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("mcp.confirm.draft_payload_invalid");
        }
    }

    private static String text(String key, Object... args) {
        String pattern = ResourceBundle.getBundle(WRITE_BUNDLE).getString(key);
        return args.length == 0 ? pattern : new MessageFormat(pattern).format(args);
    }
}
