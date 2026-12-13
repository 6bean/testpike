package com.sixbean.testpike.common.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behavior contract of the MCP outbound desensitization gate after the
 * downgrade switch retirement: every body leaving the platform is scrubbed
 * of credential and PII shapes and marked masked=1; a masking failure must
 * refuse the outbound instead of falling back to the raw body. The retired
 * key's never-read shape across production sources is pinned by
 * tools/mcp_outbound_coverage_gate.py.
 */
class McpOutboundDesensitizeGateTest {

    @Test
    void everyBodyIsScrubbedAndMarkedMasked() {
        McpOutboundDesensitizeGate gate = new McpOutboundDesensitizeGate();
        String body = "查询 13812345678 的档案，api_key: supersecretvalue123";
        McpOutboundPayload payload = gate.prepare(body);
        assertEquals(1, payload.masked());
        assertFalse(payload.body().contains("13812345678"));
        assertFalse(payload.body().contains("supersecretvalue123"));
    }

    @Test
    void emptyBodyAlwaysMarkedMasked() {
        McpOutboundDesensitizeGate gate = new McpOutboundDesensitizeGate();
        McpOutboundPayload payload = gate.prepare("");
        assertEquals(1, payload.masked());
        assertEquals("", payload.body());
    }

    @Test
    void prepareNodeScrubbedInsideJsonTreeKeepsObjectShape() {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode args = mapper.valueToTree(java.util.Map.of(
                "q", "客户手机号 13812345678",
                "token", "sk-abcdefghijklmnop"));
        McpOutboundDesensitizeGate gate = new McpOutboundDesensitizeGate();
        JsonNode scrubbed = gate.prepareNode(args, mapper);
        assertTrue(scrubbed.isObject());
        assertFalse(scrubbed.get("q").asText().contains("13812345678"));
        assertFalse(scrubbed.toString().contains("sk-abcdefghijklmnop"));
    }

    @Test
    void prepareNodeRefusesMissingArgumentTree() {
        // Fail-closed: a preparation that cannot run its masks must throw
        // (refuse the outbound), never return a raw passthrough.
        ObjectMapper mapper = new ObjectMapper();
        McpOutboundDesensitizeGate gate = new McpOutboundDesensitizeGate();
        assertThrows(RuntimeException.class, () -> gate.prepareNode(null, mapper));
    }
}
