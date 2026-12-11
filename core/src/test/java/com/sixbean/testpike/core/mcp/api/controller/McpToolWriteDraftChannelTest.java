package com.sixbean.testpike.core.mcp.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmGrantTicket;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmOutcome;
import com.sixbean.testpike.core.mcp.api.dto.McpToolWriteDraftInput;
import com.sixbean.testpike.core.mcp.domain.service.McpConfirmSettlementService;
import com.sixbean.testpike.core.batch.api.dto.BatchChangeRef;
import com.sixbean.testpike.core.batch.api.dto.EnvOverrideInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Draft-channel contract for the six MCP write capabilities (exec.start / exec.pause /
 * exec.resume / exec.rerun_failed / report.center_generate / report.export): one generic
 * core door assembles a typed payload per domain, freezes the draft initiator inside it,
 * and hands the settlement service the capability-key domain literal plus a three-part
 * plain-language digest. No persistence happens here — the write only runs through the
 * landing handlers after one human confirmation (package 1b / G1 window pins the landing).
 */
class McpToolWriteDraftChannelTest {

    private static final class Capturing implements McpConfirmSettlementService {
        String domain;
        String payloadJson;
        String summary;
        long projectId;
        Long actorId;

        @Override
        public McpConfirmGrantTicket issueGrant(String domain, String payloadJson, String summary,
                                                long projectId, Long actorId) {
            this.domain = domain;
            this.payloadJson = payloadJson;
            this.summary = summary;
            this.projectId = projectId;
            this.actorId = actorId;
            return new McpConfirmGrantTicket("cf-tw", summary, 1800L);
        }

        @Override
        public McpConfirmOutcome confirm(String confirmRef, String decision, String reason, Long operatorId) {
            throw new UnsupportedOperationException("settlement loop is covered elsewhere");
        }
    }

    private final Capturing settlement = new Capturing();
    private final McpConfirmInternalController controller =
            new McpConfirmInternalController(settlement, new ObjectMapper(), permissiveScopeDoor());

    /** Permissive scope door: the mocked ownership verdict never objects. */
    private static com.sixbean.testpike.core.mcp.domain.component.McpToolWriteScopeAdminDoor
            permissiveScopeDoor() {
        return new com.sixbean.testpike.core.mcp.domain.component.McpToolWriteScopeAdminDoor(
                org.mockito.Mockito.mock(com.sixbean.testpike.core.apiaccess.domain.component
                        .ApiAccessRowOwnership.class));
    }

    /** Freeze the initiator identity the same way the internal header carries it live. */
    @BeforeEach
    @AfterEach
    void bindOperatorHeader() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Operator-Id", "4242");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static McpToolWriteDraftInput batch(String domain, Long batchId, Integer version) {
        return new McpToolWriteDraftInput(domain, 11L, batchId, null, null, version,
                null, null, null, null, null, null, null);
    }

    @Test
    void execStartDraftFreezesBatchFieldsAndInitiator() {
        controller.draftToolWrite(new McpToolWriteDraftInput("exec.start", 11L, 31307L,
                new EnvOverrideInput("https://app.example.test", "vault:acct-1"),
                List.of(new BatchChangeRef("requirement", 901L)), null,
                null, null, null, null, null, null, null));

        assertEquals("exec.start", settlement.domain);
        assertEquals(11L, settlement.projectId);
        assertTrue(settlement.payloadJson.contains("\"batchId\":31307"), settlement.payloadJson);
        assertTrue(settlement.payloadJson.contains("https://app.example.test"), settlement.payloadJson);
        assertTrue(settlement.payloadJson.contains("\"objectId\":901"), settlement.payloadJson);
        assertTrue(settlement.payloadJson.contains("\"operatorId\":4242"),
                "the frozen draft initiator must ride inside the payload");
        assertDigestParts(settlement.summary);
        assertTrue(settlement.summary.contains("31307"), settlement.summary);
    }

    @Test
    void execPauseAndResumeCarryOptionalVersionPin() {
        controller.draftToolWrite(batch("exec.pause", 501L, 7));
        assertEquals("exec.pause", settlement.domain);
        assertTrue(settlement.payloadJson.contains("\"batchId\":501"));
        assertTrue(settlement.payloadJson.contains("\"expectedVersion\":7"));
        assertTrue(settlement.payloadJson.contains("\"operatorId\":4242"));
        assertDigestParts(settlement.summary);
        assertTrue(settlement.summary.contains("7"), settlement.summary);

        controller.draftToolWrite(batch("exec.resume", 502L, null));
        assertEquals("exec.resume", settlement.domain);
        assertTrue(settlement.payloadJson.contains("\"expectedVersion\":null"), settlement.payloadJson);
        assertDigestParts(settlement.summary);
    }

    @Test
    void execRerunFailedDraftNeedsOnlyTheBatch() {
        controller.draftToolWrite(batch("exec.rerun_failed", 503L, null));
        assertEquals("exec.rerun_failed", settlement.domain);
        assertTrue(settlement.payloadJson.contains("\"batchId\":503"));
        assertDigestParts(settlement.summary);
        assertTrue(settlement.summary.contains("503"), settlement.summary);
    }

    @Test
    void reportCenterGenerateDraftFreezesScopeAndPeriod() {
        controller.draftToolWrite(new McpToolWriteDraftInput("report.center_generate", 11L, null,
                null, null, null, 1, 2, null, "2026-11-01", "2026-11-30", null, null));
        assertEquals("report.center_generate", settlement.domain);
        assertTrue(settlement.payloadJson.contains("\"reportType\":1"));
        assertTrue(settlement.payloadJson.contains("\"scopeType\":2"));
        assertTrue(settlement.payloadJson.contains("2026-11-30"));
        assertTrue(settlement.payloadJson.contains("\"operatorId\":4242"));
        assertDigestParts(settlement.summary);
    }

    @Test
    void centerGenerateWithBlankPeriodIsRefusedAtIssuance() {
        // The generate landing requires both period boundaries; promising a draft that
        // can only be rejected there is a dead end, so the door names the missing bound here.
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.draftToolWrite(new McpToolWriteDraftInput("report.center_generate",
                        11L, null, null, null, null, 1, 1, null, null, "2026-11-30", null, null)));
        assertEquals("mcp.confirm.tool_write_fields_missing", refusal.getMessageKey());
        assertTrue(settlement.domain == null, "refusal must not issue any grant");
    }

    @Test
    void globalScopeDraftForNonAdminIsRefusedBeforeAnyGrant() {
        com.sixbean.testpike.core.apiaccess.domain.component.ApiAccessRowOwnership refusing =
                org.mockito.Mockito.mock(com.sixbean.testpike.core.apiaccess.domain.component
                        .ApiAccessRowOwnership.class);
        org.mockito.Mockito.when(refusing.membershipProblem(
                com.sixbean.testpike.core.apiaccess.domain.component.RowProjectLookup.ADMIN_ONLY_ROW,
                4242L)).thenReturn("admin-only row refusal");
        McpConfirmInternalController guarded = new McpConfirmInternalController(settlement,
                new ObjectMapper(),
                new com.sixbean.testpike.core.mcp.domain.component.McpToolWriteScopeAdminDoor(refusing));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> guarded.draftToolWrite(new McpToolWriteDraftInput("report.center_generate",
                        11L, null, null, null, null, 1, 2, null, null, null, null, null)));

        assertEquals("mcp.confirm.report_scope_admin_only", refusal.getMessageKey());
        assertTrue(settlement.domain == null, "refusal must not issue any grant");
    }

    @Test
    void reportExportDraftFreezesProjectTypeAndMask() {
        controller.draftToolWrite(new McpToolWriteDraftInput("report.export", 11L, null,
                null, null, null, null, null, null, null, null, "weekly", true));
        assertEquals("report.export", settlement.domain);
        assertTrue(settlement.payloadJson.contains("\"projectId\":11"));
        assertTrue(settlement.payloadJson.contains("\"reportType\":\"weekly\""));
        assertTrue(settlement.payloadJson.contains("\"masked\":true"));
        assertTrue(settlement.payloadJson.contains("\"operatorId\":4242"));
        assertDigestParts(settlement.summary);
    }

    @Test
    void unsupportedDomainIsRefusedNamingTheOffendingValue() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.draftToolWrite(batch("exec.unknown", 1L, null)));
        assertEquals("mcp.confirm.tool_write_domain_unsupported", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("exec.unknown"),
                "R63: the refusal must echo the offending domain value");
        assertTrue(refusal.getMessage().contains("mcp.review.confirm"),
                "R63: the refusal must quote the working confirmation entry");
    }

    @Test
    void missingRequiredFieldsAreRefusedNamingDomainAndField() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.draftToolWrite(batch("exec.start", null, null)));
        assertEquals("mcp.confirm.tool_write_fields_missing", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("exec.start"), refusal.getMessage());
        assertTrue(refusal.getMessage().contains("batchId"), refusal.getMessage());

        assertThrows(ServiceException.class, () -> controller.draftToolWrite(
                new McpToolWriteDraftInput("report.export", null, null, null, null, null,
                        null, null, null, null, null, "weekly", false)));

        // Legal counterpart: the same door passes once the field is present.
        controller.draftToolWrite(batch("exec.start", 9L, null));
        assertEquals("exec.start", settlement.domain);
        assertEquals(11L, settlement.projectId);
    }

    @Test
    void blankDomainIsRefusedBeforeAnythingIsIssued() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> controller.draftToolWrite(batch(" ", 1L, null)));
        assertEquals("mcp.confirm.tool_write_domain_unsupported", refusal.getMessageKey());
        assertNull(settlement.domain);
    }

    /** Three-part digest (touched object / change points / blast radius) per 11-16 ruling. */
    private static void assertDigestParts(String digest) {
        assertNotNull(digest);
        for (String part : new String[] {"动什么", "变更点", "影响面"}) { // no-cjk-keep: pinned user-facing digest section markers
            assertTrue(digest.contains(part), "digest must name part " + part + ": " + digest);
        }
        assertFalse(digest.contains("payloadJson"), "digest must not dump the payload");
    }
}
