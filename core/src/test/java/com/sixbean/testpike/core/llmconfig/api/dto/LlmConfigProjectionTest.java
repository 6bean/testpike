package com.sixbean.testpike.core.llmconfig.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The credential-free guarantee of the model-config projection (YK batch): the serialized shape
 * contains no key material of any kind, configured or not, and the configured flag is derived
 * from the masked placeholder's presence.
 */
class LlmConfigProjectionTest {

    private LlmConfigInfo row(String maskedKey) {
        return new LlmConfigInfo(4732L, "gpt-main", "openai", "gpt-4o", maskedKey,
                "https://api.example.com", 1, 0, "primary generation model",
                128000, "o200k", LlmConfigInput.TYPE_GENERATION, null);
    }

    @Test
    void serializedProjectionCarriesNoKeyMaterial() throws Exception {
        String json = new ObjectMapper().writeValueAsString(
                LlmConfigProjection.from(row("********")));
        assertFalse(json.toLowerCase().contains("apikey"), json);
        assertFalse(json.contains("api_key"), json);
        assertFalse(json.contains("********"), json);
        assertTrue(json.contains("\"keyConfigured\":true"), json);
    }

    @Test
    void configuredFlagTracksKeyPresence() {
        assertTrue(LlmConfigProjection.from(row("********")).keyConfigured());
        assertFalse(LlmConfigProjection.from(row(null)).keyConfigured());
    }

    @Test
    void projectionKeepsEveryAnsweredField() {
        LlmConfigProjection p = LlmConfigProjection.from(row(null));
        assertEquals(4732L, p.id());
        assertEquals("gpt-main", p.name());
        assertEquals("openai", p.provider());
        assertEquals("gpt-4o", p.modelName());
        assertEquals("https://api.example.com", p.baseUrl());
        assertEquals(LlmConfigInput.TYPE_GENERATION, p.modelType());
        assertEquals(128000, p.promptLimitTokens());
        assertEquals("o200k", p.tokenizerFamily());
        assertEquals(1, p.status());
        assertEquals(0, p.isDefault());
        assertEquals("primary generation model", p.description());
    }
}
