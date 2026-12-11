package com.sixbean.testpike.api.mcp.infrastructure.remote;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.RefusalKey;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the transport half of the keyed read refusal: what core serialized must rebuild into
 * the same key and parameters on this side, and every absent or malformed shape must degrade
 * to null instead of throwing the caller off the door. Both directions are covered because a
 * parser that only ever hits the happy branch hides its own silent blanks.
 */
class RestMcpCapabilityInvokeClientRefusalParseTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void serializedKeyAndParamsRebuildIntoTheSameRefusal() throws Exception {
        JsonNode node = json.readTree(
                "{\"key\":\"apiAccess.read.non_json\",\"params\":[502,\"<html>502 Bad Gateway\"]}");
        RefusalKey refusal = RestMcpCapabilityInvokeClient.parseRefusal(node);
        assertNotNull(refusal);
        assertEquals("apiAccess.read.non_json", refusal.key());
        assertEquals(2, refusal.params().length);
        assertEquals("502", String.valueOf(refusal.params()[0]));
        assertTrue(String.valueOf(refusal.params()[1]).contains("502 Bad Gateway"));
    }

    @Test
    void missingOrMalformedShapesParseToNull() throws Exception {
        assertNull(RestMcpCapabilityInvokeClient.parseRefusal(null));
        assertNull(RestMcpCapabilityInvokeClient.parseRefusal(json.readTree("null")));
        assertNull(RestMcpCapabilityInvokeClient.parseRefusal(json.readTree("\"text\"")));
        assertNull(RestMcpCapabilityInvokeClient.parseRefusal(json.readTree("{\"params\":[1]}")));
        RefusalKey noParams = RestMcpCapabilityInvokeClient
                .parseRefusal(json.readTree("{\"key\":\"some.key\"}"));
        assertNotNull(noParams);
        assertEquals(0, noParams.params().length);
    }
}
