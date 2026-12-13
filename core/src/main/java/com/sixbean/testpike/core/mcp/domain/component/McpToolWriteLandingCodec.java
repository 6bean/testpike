package com.sixbean.testpike.core.mcp.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Component;

/**
 * Shared payload reader for the tool-write landing handlers. Every handler re-reads
 * the frozen draft payload through this one place, so the refusal shape (which domain
 * could not be parsed, that nothing ran, where to redo the draft) stays identical across
 * channels and the same sentence pair is maintained in the locale dictionaries once.
 */
@Component
public class McpToolWriteLandingCodec {

    private final ObjectMapper objectMapper;

    public McpToolWriteLandingCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Deserialize the drafted payload for {@code domain} into its canonical record type.
     * A payload that cannot be read is a loud refusal with zero side effects — the grant
     * is already consumed by that point, so the caller must re-issue the draft.
     */
    public <T> T read(String domain, String payloadJson, Class<T> payloadType) {
        try {
            return objectMapper.readValue(payloadJson, payloadType);
        } catch (Exception e) {
            throw new ServiceException("The drafted content of write channel \"" + domain
                    + "\" could not be parsed at confirmation time and nothing was executed:"
                    + " please re-issue this write in the conversation panel and confirm the"
                    + " new draft",
                    BizErrorCode.VALIDATION_ERROR)
                    .withMessageKey("mcp.confirm.landing_payload_invalid", domain);
        }
    }
}
