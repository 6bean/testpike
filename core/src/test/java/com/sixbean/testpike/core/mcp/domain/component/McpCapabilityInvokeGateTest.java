package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeGate.Action;
import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeGate.Decision;
import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeGate.Request;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behaviour of the single decision point that lets an agent address a capability by key.
 *
 * <p>Each case drives the real component and reads the real message: the pointer an agent
 * follows to recover is part of the contract, not decoration, so it is asserted by text.
 */
class McpCapabilityInvokeGateTest {

    private final McpCapabilityInvokeGate gate = new McpCapabilityInvokeGate();

    private static Request readCapability(String key, String scope, String... granted) {
        return new Request(key, scope, true, false, false, null, null, List.of(granted), false, false);
    }

    private static Request writeCapability(String key, String scope, boolean idempotentRequired,
                                          boolean confirmRefSupplied, boolean idempotencyKeySupplied,
                                          String... granted) {
        return new Request(key, scope, true, true, idempotentRequired, null, null,
                List.of(granted), confirmRefSupplied, idempotencyKeySupplied);
    }

    @Test
    void missingKeyRefusesAndPointsAtTheDiscoveryEntries() {
        Decision decision = gate.decide(readCapability("   ", "mcp.case.read", "mcp.*"));

        assertEquals(Action.REFUSE, decision.action());
        assertTrue(decision.message().contains("search_capabilities"),
                "a refusal must name the entry that lists what the token may address");
        assertTrue(decision.message().contains("list_capabilities"),
                "the discovery pointer must name both listing entries");
    }

    @Test
    void unexposedCapabilityRefuses() {
        Request request = new Request("case.create", "mcp.case.write", false, true, true,
                null, null, List.of("mcp.*"), false, true);

        Decision decision = gate.decide(request);

        assertEquals(Action.REFUSE, decision.action());
        assertTrue(decision.message().contains("case.create"),
                "the refusal must name the capability that was addressed");
    }

    @Test
    void familyWildcardGrantsTheScopeBelowIt() {
        Decision decision = gate.decide(readCapability("case.detail", "mcp.case.read", "mcp.case.*"));

        assertEquals(Action.EXECUTE_READ, decision.action());
        assertTrue(decision.allowed());
    }

    @Test
    void otherFamilyScopeRefusesAndNamesWhatWasNeeded() {
        Decision decision = gate.decide(readCapability("case.detail", "mcp.case.read", "mcp.report.*"));

        assertEquals(Action.REFUSE, decision.action());
        assertTrue(decision.message().contains("mcp.case.read"),
                "the refusal must name the scope the capability needs");
        assertTrue(decision.message().contains("case.detail"),
                "the refusal must name the capability that was addressed");
    }

    @Test
    void projectBoundCapabilityRefusesCallerFromAnotherProject() {
        Request request = new Request("case.list", "mcp.case.read", true, false, false,
                42L, 7L, List.of("mcp.*"), false, false);

        Decision decision = gate.decide(request);

        assertEquals(Action.REFUSE, decision.action());
        assertTrue(decision.message().contains("42") && decision.message().contains("7"),
                "the refusal must name both the owning project and the calling project");
    }

    @Test
    void projectBoundCapabilityIsReachableInsideItsProject() {
        Request request = new Request("case.list", "mcp.case.read", true, false, false,
                42L, 42L, List.of("mcp.*"), false, false);

        assertEquals(Action.EXECUTE_READ, gate.decide(request).action());
    }

    @Test
    void writeWithoutIdempotencyKeyIsRefusedBeforeAnythingRuns() {
        Decision decision = gate.decide(writeCapability("case.create", "mcp.case.write",
                true, true, false, "mcp.*"));

        assertEquals(Action.REFUSE, decision.action());
        assertTrue(decision.message().contains("idempotency_key"),
                "the refusal must name the argument that is missing");
    }

    @Test
    void writeWithoutConfirmationReferenceIssuesOneInsteadOfExecuting() {
        Decision decision = gate.decide(writeCapability("case.create", "mcp.case.write",
                true, false, true, "mcp.*"));

        assertEquals(Action.AWAIT_CONFIRMATION, decision.action());
        assertTrue(decision.message().contains("mcp.review.confirm"),
                "the message must name the entry that finishes the confirmation");
        assertFalse(decision.message().isEmpty(),
                "the pending state must explain the next step rather than stay silent");
    }

    @Test
    void writeHoldingConfirmationReferenceExecutes() {
        Decision decision = gate.decide(writeCapability("case.create", "mcp.case.write",
                true, true, true, "mcp.*"));

        assertEquals(Action.EXECUTE_WRITE, decision.action());
        assertTrue(decision.allowed());
    }
}
