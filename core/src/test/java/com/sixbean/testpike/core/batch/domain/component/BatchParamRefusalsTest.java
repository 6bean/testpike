package com.sixbean.testpike.core.batch.domain.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.ConfigCipher;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the batch parameter snapshot envelope:
 * every refusal carries its dictionary key, the failing business code, a
 * fallback sentence naming the repair entry, and the params the locale
 * sentence interpolates. The resolver must surface those keys on both the
 * assembly and the read path, and a working cipher must stay unaffected.
 */
class BatchParamRefusalsTest {

    private static final String AES_KEY = "0123456789abcdef0123456789abcdef";

    private BatchParamResolver resolverWith(ConfigCipher cipher) {
        return new BatchParamResolver(null, null, null, null, cipher, new ObjectMapper());
    }

    @Test
    void cipherNotConfiguredNamesKeyAndEntry() {
        ServiceException e = BatchParamRefusals.cipherNotConfigured();
        assertEquals("batch.paramSnapshot.cipherNotConfigured", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("CONFIG_AES_KEY"), "key named: " + e.getMessage());
        assertTrue(e.getMessage().contains(BatchParamRefusals.DEPLOY_CONFIG),
                "repair entry quoted: " + e.getMessage());
        assertTrue(e.getMessage().contains("example:"), "example given: " + e.getMessage());
        assertEquals(0, e.getParams().length);
    }

    @Test
    void encryptFailedStatesOutcomeAndEntry() {
        ServiceException e = BatchParamRefusals.encryptFailed();
        assertEquals("batch.paramSnapshot.encryptFailed", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.INTERNAL_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("not started"), "outcome stated: " + e.getMessage());
        assertTrue(e.getMessage().contains(BatchParamRefusals.BATCH_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void envelopeShapeInvalidNamesFallback() {
        ServiceException e = BatchParamRefusals.envelopeShapeInvalid();
        assertEquals("batch.paramSnapshot.envelopeShapeInvalid", e.getMessageKey());
        assertTrue(e.getMessage().contains("live parameter lookup"),
                "fallback named: " + e.getMessage());
        assertTrue(e.getMessage().contains(BatchParamRefusals.BATCH_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void decryptFailedNamesRotationCause() {
        ServiceException e = BatchParamRefusals.decryptFailed();
        assertEquals("batch.paramSnapshot.decryptFailed", e.getMessageKey());
        assertTrue(e.getMessage().contains("rotated"), "cause named: " + e.getMessage());
        assertTrue(e.getMessage().contains("CONFIG_AES_KEY"),
                "deployment key named: " + e.getMessage());
    }

    @Test
    void resolverSurfacesKeysOnAssemblyAndReadPaths() {
        ServiceException missingKey = assertThrows(ServiceException.class,
                () -> resolverWith(new ConfigCipher("")).toEnvelope(new LinkedHashMap<>()));
        assertEquals("batch.paramSnapshot.cipherNotConfigured", missingKey.getMessageKey());

        ServiceException wrongShape = assertThrows(ServiceException.class,
                () -> resolverWith(new ConfigCipher("")).fromEnvelope("plain-text"));
        assertEquals("batch.paramSnapshot.envelopeShapeInvalid", wrongShape.getMessageKey());

        ConfigCipher cipher = new ConfigCipher(AES_KEY);
        BatchParamResolver working = resolverWith(cipher);
        Map<String, Object> sections = new LinkedHashMap<>();
        sections.put(BatchParamResolver.SECTION_ENV_VARS, Map.of("k", "v"));
        String envelope = working.toEnvelope(sections);
        assertTrue(envelope.startsWith(BatchParamResolver.ENC_PREFIX), "envelope written");

        String nonJsonEnvelope = BatchParamResolver.ENC_PREFIX + cipher.encrypt("not-json-body");
        ServiceException brokenRead = assertThrows(ServiceException.class,
                () -> working.fromEnvelope(nonJsonEnvelope));
        assertEquals("batch.paramSnapshot.decryptFailed", brokenRead.getMessageKey());
    }
}
