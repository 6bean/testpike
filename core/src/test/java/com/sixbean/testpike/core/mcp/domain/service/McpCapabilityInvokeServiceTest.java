package com.sixbean.testpike.core.mcp.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.mcp.api.dto.McpCapabilityInvokeView;
import com.sixbean.testpike.core.mcp.domain.component.McpCapabilityInvokeResolution;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behaviour of the key-addressed invoke door against the live registry.
 *
 * <p>Covered contracts: (1) a key that no registry row carries is refused with the discovery entry
 * that lists what the token may address, instead of an empty answer; (2) a token whose scopes do
 * not cover the required scope is refused and told which scope the capability needs; (3) a
 * capability that changes data is answered with the tool route that carries its idempotency and
 * confirmation obligations and is not executed on this face; (4) the refusal text always names the
 * addressed key, so the caller can tell which of several calls was refused.
 *
 * <p>The read execution path runs through the endpoint pass-through channel and is exercised on the
 * live probe, not here: this suite pins the answer surface the agent dispatches on.
 */
@SpringBootTest(classes = CoreApplication.class)
class McpCapabilityInvokeServiceTest {

    @Autowired
    private McpCapabilityInvokeService invokeService;

    @Test
    void unknownKeyIsRefusedWithTheDiscoveryPointer() {
        McpCapabilityInvokeView view = invokeService.invoke("no_such.capability", Map.of(), List.of("mcp.*"), null, 7L, 11L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_REFUSE);
        assertThat(view.message()).contains("no_such.capability").contains("search_capabilities");
        assertThat(view.writeFlag()).isFalse();
        assertThat(view.endpointKey()).isNull();
        assertThat(view.readResult()).isNull();
    }

    @Test
    void scopeOutsideTheTokenIsRefusedNamingTheRequiredScope() {
        McpCapabilityInvokeView view = invokeService.invoke("doc.get", Map.of(), List.of("mcp.case"), null, 7L, 11L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_REFUSE);
        assertThat(view.capabilityKey()).isEqualTo("doc.get");
        assertThat(view.message()).contains("doc.get").contains("mcp.doc");
        assertThat(view.readResult()).isNull();
    }

    @Test
    void writeCapabilityIsAnsweredWithItsToolRoute() {
        McpCapabilityInvokeView view = invokeService.invoke("create_case", Map.of(), List.of("mcp.*"), null, 7L, 11L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_TOOL_NAME);
        assertThat(view.capabilityKey()).isEqualTo("create_case");
        assertThat(view.writeFlag()).isTrue();
        assertThat(view.message()).contains("create_case").contains("idempotency").contains("mcp.review.confirm");
        assertThat(view.endpointKey()).isNull();
        assertThat(view.readResult()).isNull();
    }

    @Test
    void blankKeyIsRefusedRatherThanSilentlyIgnored() {
        McpCapabilityInvokeView view = invokeService.invoke("  ", Map.of(), List.of("mcp.*"), null, 7L, 11L);

        assertThat(view.action()).isEqualTo(McpCapabilityInvokeResolution.ACTION_REFUSE);
        assertThat(view.message()).contains("search_capabilities");
    }
}
