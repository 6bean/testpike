package com.sixbean.testpike.core.help.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the help chapter refusals: each branch carries a
 * stable dictionary key, the values its sentence names, and an English fallback
 * that still quotes the repairing entry.
 */
class HelpDocRefusalsTest {

    @Test
    void domainCodeRequiredCarriesItsKey() {
        ServiceException refusal = HelpDocRefusals.domainCodeRequired();
        assertKey(refusal, "help.doc.domain_code_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("help entry"),
                "repair entry must appear literally");
    }

    @Test
    void versionRequiredCarriesItsKey() {
        ServiceException refusal = HelpDocRefusals.versionRequired();
        assertKey(refusal, "help.doc.version_required");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
        assertTrue(refusal.getMessage().contains("version value"),
                "the sentence must name the missing field");
    }

    @Test
    void versionKeyMissingCarriesTheConfigKey() {
        ServiceException refusal = HelpDocRefusals.versionKeyMissing("help.doc-version");
        assertKey(refusal, "help.doc.version_key_missing", "help.doc-version");
        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains("System Settings"),
                "repair entry must appear literally");
    }
}
