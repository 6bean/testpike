package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.util.ActionJsonValidator;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A manually edited script that fails action validation must be refused with the
 * dictionary key plus the joined validation reasons.
 */
class ManualEditValidatorRefusalKeysTest {

    private static final String INVALID = "{\"version\":\"v2\"}";

    @Test
    void manualEditFailureCarriesStableKeyAndReasons() {
        ManualEditValidator validator =
                new ManualEditValidator(new ActionJsonValidator(), new StepAliasLookupStub(),
                        new ConfigCacheHolder());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> validator.check(7L, 4, INVALID));

        assertEquals("script.manual.invalid", refusal.getMessageKey());
        Object[] params = refusal.getParams();
        assertEquals(1, params.length);
        assertTrue(params[0].toString().contains("caseId"),
                "validation reasons lost the caseId entry: " + params[0]);
    }
}
