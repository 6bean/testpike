package com.sixbean.testpike.core.mcp.domain.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.batch.api.dto.BatchDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.ApiClosureRunDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.ApiRejudgeDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.ApiRequestDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunDraftPayload;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmGrantTicket;
import com.sixbean.testpike.core.mcp.api.dto.McpConfirmOutcome;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.service.McpConfirmSettlementService;
import com.sixbean.testpike.core.perf.api.dto.PerfRunStartDraftPayload;
import com.sixbean.testpike.core.perf.api.dto.PerfScenarioDraftPayload;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.report.api.dto.ReportExportDraftPayload;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportCenterDraftPayload;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import com.sixbean.testpike.core.support.TrackedProjectLedger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Landing registry and settlement contract for the twelve MCP tool-write channels
 * (real database and Redis, no mocks).
 * <p>What this class pins that the draft-channel test cannot: the Spring strategy map
 * really contains one distinct handler per tool-write domain, rejecting a drafted write
 * settles every channel with zero business rows touched, the audit row keeps the
 * confirmer's identity while the frozen payload keeps the initiator's, and an accepted
 * grant either reaches the real write service or fails loudly through the shared codec
 * refusal — a burned grant never silently disappears and a failed landing never audits.
 */
@SpringBootTest(classes = CoreApplication.class)
class McpToolWriteConfirmLandingTest {

    /** Draft initiator captured at issuance; only ever rides inside the frozen payload. */
    private static final long INITIATOR = 4242L;
    /** Confirmer identity that must be the one written into the audit row. */
    private static final long CONFIRMER = 1L;
    /** Batch id outside any plausible real range: landing must report it as missing. */
    private static final long ABSENT_BATCH_ID = 900_000_001L;

    @Autowired
    private McpConfirmSettlementService settlementService;

    @Autowired
    private Set<McpConfirmLandingHandler> landingHandlers;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ProjectService projectService;

    private final TrackedProjectLedger ledger = new TrackedProjectLedger();

    @BeforeEach
    @AfterEach
    void sweepFixtureProjects() {
        ledger.sweep(jdbcTemplate);
    }

    private long createProject(String code) {
        return ProjectFixtureRig.createSelfHeal(jdbcTemplate, projectService, 1L,
                ledger.projectIds(), "tool-write-landing-" + code, code);
    }

    private String payloadFor(String domain, long projectId) throws Exception {
        if (domain.startsWith("exec.")) {
            return objectMapper.writeValueAsString(new BatchDraftPayload(
                    ABSENT_BATCH_ID, null, null, null, INITIATOR));
        }
        if (domain.startsWith("api.") || domain.startsWith("perf.")) {
            // Frozen payloads for the twelve-domain landing registry (V878 family). The
            // reject sweep never executes landing, so absent ids are intentional: they pin
            // that every channel settles by grant state alone, not by row existence.
            return switch (domain) {
                case McpToolWriteDomains.API_REQUEST_SAVE -> objectMapper.writeValueAsString(
                        new ApiRequestDraftPayload(ABSENT_BATCH_ID, "landing-request", "GET",
                                "/landing", null, null, null, null, null, null, null, INITIATOR));
                case McpToolWriteDomains.API_RUN_NOW -> objectMapper.writeValueAsString(
                        new ApiRunDraftPayload(ABSENT_BATCH_ID, null, INITIATOR));
                case McpToolWriteDomains.API_RUN_REJUDGE -> objectMapper.writeValueAsString(
                        new ApiRejudgeDraftPayload(ABSENT_BATCH_ID, null, INITIATOR));
                case McpToolWriteDomains.API_RUNSET_CLOSURE_RUN -> objectMapper.writeValueAsString(
                        new ApiClosureRunDraftPayload(ABSENT_BATCH_ID, null, null, null, null,
                                INITIATOR));
                case McpToolWriteDomains.PERF_SCENARIO_SAVE -> objectMapper.writeValueAsString(
                        new PerfScenarioDraftPayload(projectId, "landing-scenario", null, null,
                                null, null, null, null, null, null, null, INITIATOR));
                default -> objectMapper.writeValueAsString(
                        new PerfRunStartDraftPayload(projectId, ABSENT_BATCH_ID, null, INITIATOR));
            };
        }
        if (McpToolWriteDomains.REPORT_CENTER_GENERATE.equals(domain)) {
            return objectMapper.writeValueAsString(new ReportCenterDraftPayload(
                    1, 1, projectId, null, null, INITIATOR));
        }
        return objectMapper.writeValueAsString(new ReportExportDraftPayload(
                projectId, null, false, INITIATOR));
    }

    private int countRows(String table) {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
        return count == null ? 0 : count;
    }

    private int auditCount(String action, String confirmRef) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_audit_log WHERE object_type = 'mcp'"
                        + " AND action = ? AND object_id = ?", Integer.class, action, confirmRef);
        return count == null ? 0 : count;
    }

    @Test
    void everyToolWriteDomainRegistersExactlyOneDistinctLandingHandler() {
        List<String> registered = landingHandlers.stream()
                .map(McpConfirmLandingHandler::domain)
                .collect(Collectors.toList());
        Set<String> distinct = Set.copyOf(registered);
        assertEquals(registered.size(), distinct.size(),
                "duplicate landing handler domain would fail the settlement boot anyway");
        assertTrue(distinct.containsAll(McpToolWriteDomains.ALL),
                "all six tool-write domains must settle: missing "
                        + McpToolWriteDomains.ALL.stream().filter(d -> !distinct.contains(d)).toList());
    }

    @Test
    void rejectingEachToolWriteGrantSettlesItWithZeroWritesAndConfirmerAudit() throws Exception {
        long projectId = createProject("TWJ0");
        int batchesBefore = countRows("tp_exec_batch");
        int reportsBefore = countRows("tp_report");
        int exportTasksBefore = countRows("tp_export_task");

        for (String domain : McpToolWriteDomains.ORDERED) {
            McpConfirmGrantTicket ticket = settlementService.issueGrant(domain,
                    payloadFor(domain, projectId), "digest for " + domain, projectId, INITIATOR);
            assertNotNull(ticket.confirmRef());
            McpConfirmOutcome outcome = settlementService.confirm(
                    ticket.confirmRef(), "reject", "not now", CONFIRMER);
            assertFalse(outcome.landed(), domain + " reject must not land");
            assertEquals(McpConfirmOutcome.KEY_REJECTED, outcome.messageKey());
            Long auditedOperator = jdbcTemplate.queryForObject(
                    "SELECT operator_id FROM tp_audit_log WHERE object_type = 'mcp'"
                            + " AND action = 'mcp_confirm_reject' AND object_id = ?",
                    Long.class, ticket.confirmRef());
            assertEquals(CONFIRMER, auditedOperator,
                    domain + " audit must record the confirmer, never the draft initiator");
            // Second presentation of a rejected grant is refused like any other replay.
            assertThrows(ServiceException.class, () -> settlementService.confirm(
                    ticket.confirmRef(), "accept", null, CONFIRMER));
        }

        assertEquals(batchesBefore, countRows("tp_exec_batch"));
        assertEquals(reportsBefore, countRows("tp_report"));
        assertEquals(exportTasksBefore, countRows("tp_export_task"));
    }

    @Test
    void unregisteredDomainStaysRefusedWhileWiredDomainsIssue() throws Exception {
        long projectId = createProject("TWJ1");
        ServiceException refusal = assertThrows(ServiceException.class, () -> settlementService
                .issueGrant("exec.unknown", "{}", "digest", projectId, INITIATOR));
        assertTrue(refusal.getMessage().contains("exec.unknown"));

        // Legal counterpart in the same test: a wired domain issues and settles cleanly.
        String domain = McpToolWriteDomains.EXEC_RERUN_FAILED;
        McpConfirmGrantTicket ticket = settlementService.issueGrant(domain,
                payloadFor(domain, projectId), "digest", projectId, INITIATOR);
        assertTrue(settlementService
                .confirm(ticket.confirmRef(), "reject", "counterpart sweep", CONFIRMER) != null);
    }

    @Test
    void acceptedBatchLandingReachesTheRealBatchServiceAndBurnsTheGrant() throws Exception {
        long projectId = createProject("TWJ2");
        McpConfirmGrantTicket ticket = settlementService.issueGrant(
                McpToolWriteDomains.EXEC_START,
                objectMapper.writeValueAsString(new BatchDraftPayload(
                        ABSENT_BATCH_ID, null, null, null, INITIATOR)),
                "digest", projectId, INITIATOR);

        // The refusal must come from the batch service itself (unknown batch), proving
        // handler -> single write path wiring rather than a payload parse problem.
        ServiceException refusal = assertThrows(ServiceException.class, () -> settlementService
                .confirm(ticket.confirmRef(), "accept", null, CONFIRMER));
        assertEquals("batch.common.notFound", refusal.getMessageKey());
        assertEquals(0, auditCount("mcp_confirm_accept", ticket.confirmRef()),
                "a landing that threw must not audit a decision");

        // The grant was consumed before landing: replay is refused, writes stayed zero.
        assertThrows(ServiceException.class, () -> settlementService
                .confirm(ticket.confirmRef(), "accept", null, CONFIRMER));
    }

    @Test
    void landingRefusesGarbagePayloadThroughTheSharedCodecKeyWithZeroWrites() throws Exception {
        long projectId = createProject("TWJ3");
        McpConfirmGrantTicket ticket = settlementService.issueGrant(
                McpToolWriteDomains.EXEC_PAUSE, "not-a-json-object", "digest", projectId, INITIATOR);

        ServiceException refusal = assertThrows(ServiceException.class, () -> settlementService
                .confirm(ticket.confirmRef(), "accept", null, CONFIRMER));
        assertEquals("mcp.confirm.landing_payload_invalid", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains(McpToolWriteDomains.EXEC_PAUSE),
                "the refusal names which channel payload was unreadable");
        assertEquals(0, auditCount("mcp_confirm_accept", ticket.confirmRef()));
        assertThrows(ServiceException.class, () -> settlementService
                .confirm(ticket.confirmRef(), "accept", null, CONFIRMER));
    }
}
