package com.sixbean.testpike.core.script.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A confirm envelope whose payload cannot be parsed must refuse with a stable
 * message key, so the page can render the guidance sentence in the reader's
 * language while the Chinese text stays as fallback.
 */
class ScriptWritebackConfirmLandingRefusalKeysTest {

    private final ScriptWritebackConfirmLanding landing =
            new ScriptWritebackConfirmLanding(new ObjectMapper(), null);

    @Test
    void unparsablePayloadCarriesKey() {
        McpConfirmEnvelope envelope = new McpConfirmEnvelope(
                ScriptWritebackConfirmLanding.DOMAIN, "{not-json", "summary", 0L, null);

        ServiceException refusal = assertThrows(ServiceException.class, () -> landing.land(envelope));

        assertEquals("script.writeback.payload_invalid", refusal.getMessageKey());
    }
}
