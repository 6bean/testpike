package com.sixbean.testpike.core.mcp.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.audit.api.dto.AuditLogInput;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmGrantTicket;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmOutcome;
import com.sixbean.testpike.core.mcp.domain.component.McpCallRefusals;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmGrantStore;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.service.McpConfirmSettlementService;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Confirmation loop over the registered landing handlers (strategy map, no branching).
 * <p>Order of checks is deliberate: decision word first, then atomic consumption, then
 * landing — so a malformed request never burns a grant while a burned grant always
 * corresponds to a recorded human decision (audit after either terminal path).
 */
@Service
public class McpConfirmSettlementServiceImpl implements McpConfirmSettlementService {

    static final String DECISION_ACCEPT = "accept";
    static final String DECISION_REJECT = "reject";
    static final String AUDIT_TYPE = "mcp";
    static final String AUDIT_ACCEPT = "mcp_confirm_accept";
    static final String AUDIT_REJECT = "mcp_confirm_reject";

    private final McpConfirmGrantStore grantStore;
    private final Map<String, McpConfirmLandingHandler> landingHandlers;
    private final AuditLogService auditLogService;

    public McpConfirmSettlementServiceImpl(McpConfirmGrantStore grantStore,
                                          Set<McpConfirmLandingHandler> handlers,
                                          AuditLogService auditLogService) {
        this.grantStore = grantStore;
        this.auditLogService = auditLogService;
        this.landingHandlers = new LinkedHashMap<>();
        for (McpConfirmLandingHandler handler : handlers) {
            McpConfirmLandingHandler previous = this.landingHandlers.putIfAbsent(handler.domain(), handler);
            if (previous != null) {
                throw new IllegalStateException("duplicate MCP confirm landing handler for domain "
                        + handler.domain());
            }
        }
    }

    @Override
    public McpConfirmGrantTicket issueGrant(String domain, String payloadJson, String summary,
                                            long projectId, Long actorId) {
        if (domain == null || domain.isBlank()
                || payloadJson == null || payloadJson.isBlank()
                || summary == null || summary.isBlank()) {
            throw McpCallRefusals.draftIncomplete();
        }
        if (!landingHandlers.containsKey(domain)) {
            // Fail-closed: opening a gate with no settling path would strand the draft.
            throw McpCallRefusals.domainUnwired(domain);
        }
        return grantStore.issue(new McpConfirmEnvelope(domain, payloadJson, summary, projectId, actorId));
    }

    @Override
    public McpConfirmOutcome confirm(String confirmRef, String decision, String reason, Long operatorId) {
        if (confirmRef == null || confirmRef.isBlank()) {
            throw McpCallRefusals.confirmRefBlank();
        }
        String normalized = decision == null ? "" : decision.trim().toLowerCase();
        if (!DECISION_ACCEPT.equals(normalized) && !DECISION_REJECT.equals(normalized)) {
            // Guard before consumption: an illegal word must not burn the grant.
            throw McpCallRefusals.decisionIllegal(decision);
        }
        McpConfirmEnvelope envelope = grantStore.take(confirmRef);
        if (envelope == null) {
            // Covers expiry, forged references and every second presentation (replay,
            // UI-channel race): one refusal sentence, no enumeration oracle.
            throw McpCallRefusals.grantInvalid();
        }
        boolean landed;
        if (DECISION_ACCEPT.equals(normalized)) {
            McpConfirmLandingHandler handler = landingHandlers.get(envelope.domain());
            try {
                handler.land(envelope);
            } catch (ServiceException e) {
                throw e;
            } catch (Exception e) {
                throw McpCallRefusals.landFailed(e.getMessage());
            }
            landed = true;
        } else {
            landed = false;
        }
        recordAudit(confirmRef, envelope, normalized, reason, operatorId);
        String summary = envelope.summary();
        if (landed) {
            return new McpConfirmOutcome(envelope.domain(), normalized, true,
                    "已按草案执行：" + summary, // no-cjk-keep: fallback sentence kept as-is, key carries the localized copy
                    McpConfirmOutcome.KEY_EXECUTED, List.of(summary));
        }
        return new McpConfirmOutcome(envelope.domain(), normalized, false,
                "已拒绝该草案，未做任何变更：" + summary, // no-cjk-keep: fallback sentence kept as-is, key carries the localized copy
                McpConfirmOutcome.KEY_REJECTED, List.of(summary));
    }

    private void recordAudit(String confirmRef, McpConfirmEnvelope envelope,
                             String normalized, String reason, Long operatorId) {
        Map<String, Object> before = new HashMap<>();
        before.put("summary", envelope.summary());
        before.put("domain", envelope.domain());
        Map<String, Object> after = new HashMap<>();
        after.put("decision", normalized);
        after.put("channel", "session");
        after.put("reason", reason);
        after.put("projectId", envelope.projectId());
        auditLogService.record(new AuditLogInput(operatorId, envelope.projectId(), AUDIT_TYPE,
                confirmRef, DECISION_ACCEPT.equals(normalized) ? AUDIT_ACCEPT : AUDIT_REJECT,
                before, after));
    }
}
