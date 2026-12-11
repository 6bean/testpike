package com.sixbean.testpike.core.mcp.domain.component;

import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityResolveView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behaviour of the key-addressed verdict: which capability a token may address, which channel it
 * takes, and what every refusal hands back so the caller can recover without guessing.
 */
class McpCapabilityInvokeResolutionTest {

    private final McpCapabilityInvokeGate gate = new McpCapabilityInvokeGate();

    private static McpCapabilityInvokeResolution.Facts readFacts() {
        return new McpCapabilityInvokeResolution.Facts("case.list", "mcp.read", true, false, false, null,
                "GET /internal/cases");
    }

    private static McpCapabilityInvokeResolution.Facts writeFacts() {
        return new McpCapabilityInvokeResolution.Facts("case.create", "mcp.case", true, true, true, null, null);
    }

    @Test
    void readCapabilityExecutesThroughThePassThroughChannel() {
        McpCapabilityResolveView view = McpCapabilityInvokeResolution.resolve(
                readFacts(), gate, List.of("mcp.read"), 7L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_READ);
        assertThat(view.capabilityKey()).isEqualTo("case.list");
        assertThat(view.message()).isEmpty();
        assertThat(view.writeFlag()).isFalse();
        assertThat(view.endpointKey()).isEqualTo("GET /internal/cases");
    }

    @Test
    void familyWildcardGrantsAReadCapability() {
        McpCapabilityInvokeResolution.Facts facts = new McpCapabilityInvokeResolution.Facts(
                "case.list", "mcp.case.read", true, false, false, null, "GET /internal/cases");

        McpCapabilityResolveView view = McpCapabilityInvokeResolution.resolve(
                facts, gate, List.of("mcp.case.*"), 7L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_READ);
    }

    @Test
    void aTokenWithoutTheScopeIsRefusedAndPointedAtDiscovery() {
        McpCapabilityResolveView view = McpCapabilityInvokeResolution.resolve(
                readFacts(), gate, List.of("mcp.exec"), 7L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_REFUSE);
        assertThat(view.message()).contains("mcp.read").contains("list_capabilities");
    }

    @Test
    void aHiddenCapabilityIsRefusedEvenWhenTheScopeMatches() {
        McpCapabilityInvokeResolution.Facts hidden = new McpCapabilityInvokeResolution.Facts(
                "case.list", "mcp.read", false, false, false, null, "GET /internal/cases");

        McpCapabilityResolveView view = McpCapabilityInvokeResolution.resolve(
                hidden, gate, List.of("mcp.read"), 7L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_REFUSE);
        assertThat(view.message()).contains("not open for agent calls");
    }

    @Test
    void aProjectBoundCapabilityIsRefusedForAnotherProject() {
        McpCapabilityInvokeResolution.Facts bound = new McpCapabilityInvokeResolution.Facts(
                "case.list", "mcp.read", true, false, false, 11L, "GET /internal/cases");

        McpCapabilityResolveView view = McpCapabilityInvokeResolution.resolve(
                bound, gate, List.of("mcp.read"), 7L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_REFUSE);
        assertThat(view.message()).contains("project 11").contains("project 7");
    }

    @Test
    void aWriteCapabilityRoutesToItsToolNameInsteadOfExecutingHere() {
        McpCapabilityResolveView view = McpCapabilityInvokeResolution.resolve(
                writeFacts(), gate, List.of("mcp.case"), 7L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_TOOL_NAME);
        assertThat(view.writeFlag()).isTrue();
        assertThat(view.message()).contains("'case.create'").contains("idempotency key");
        assertThat(view.message()).doesNotContain("was issued");
        assertThat(view.endpointKey()).isNull();
    }

    @Test
    void aWriteCapabilityWithoutIdempotencyObligationStillRoutesToItsToolName() {
        McpCapabilityInvokeResolution.Facts write = new McpCapabilityInvokeResolution.Facts(
                "case.tag", "mcp.case", true, true, false, null, null);

        McpCapabilityResolveView view = McpCapabilityInvokeResolution.resolve(
                write, gate, List.of("mcp.case"), 7L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_TOOL_NAME);
        assertThat(view.message()).contains("'case.tag'");
    }

    @Test
    void anUnauthorizedWriteIsRefusedBeforeAnyRoutingHappens() {
        McpCapabilityResolveView view = McpCapabilityInvokeResolution.resolve(
                writeFacts(), gate, List.of("mcp.read"), 7L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_REFUSE);
        assertThat(view.message()).contains("mcp.case");
    }

    @Test
    void anUnknownKeyIsRefusedWithTheDiscoveryPointer() {
        McpCapabilityResolveView view = McpCapabilityInvokeResolution.unknown("case.nope");

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_REFUSE);
        assertThat(view.message()).contains("case.nope").contains("list_capabilities");
        assertThat(view.endpointKey()).isNull();
    }
}
