package com.sixbean.testpike.core.config.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the encrypted configuration refusals: each refusal
 * carries its stable dictionary key and the English fallback still names the
 * literal repair entry.
 */
class ConfigRefusalsTest {

    @Test
    void encryptFailureCarriesItsKey() {
        ServiceException refusal = ConfigRefusals.encryptFailed();
        assertEquals("config.cipher.encrypt_failed", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("Configuration Management"),
                "fallback sentence must name the settings entry: " + refusal.getMessage());
    }

    @Test
    void decryptFailureCarriesItsKey() {
        ServiceException refusal = ConfigRefusals.decryptFailed();
        assertEquals("config.cipher.decrypt_failed", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains("CONFIG_AES_KEY"),
                "fallback sentence must name the key: " + refusal.getMessage());
    }

    @Test
    void missingKeyCarriesItsKeyAndRepairStep() {
        ServiceException refusal = ConfigRefusals.keyMissing();
        assertEquals("config.cipher.key_missing", refusal.getMessageKey());
        assertTrue(refusal.getMessage().contains(".env"),
                "fallback sentence must name the config file: " + refusal.getMessage());
    }
}
