package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the non-UI step refusals: every sentence the step
 * validator can refuse with carries a stable dictionary key (so the interface
 * layer can render it in the user's language) plus the offending value as a
 * positional parameter, while the English sentence stays as the fallback and
 * still names that value.
 */
class NonUiStepRefusalsTest {

    private static void assertKey(ServiceException refusal, String expectedKey, String... params) {
        assertEquals(expectedKey, refusal.getMessageKey());
        Object[] actual = refusal.getParams() == null ? new Object[0] : refusal.getParams();
        assertEquals(params.length, actual.length);
        for (int i = 0; i < params.length; i++) {
            assertEquals(params[i], actual[i]);
            assertTrue(refusal.getMessage().contains(params[i]),
                    "fallback sentence must name the offending value: " + params[i]);
        }
    }

    @Test
    void connectionMissingCarriesTheStepAction() {
        assertKey(NonUiStepRefusals.connectionMissing("sql.assert"),
                "script.nonui.connection_missing", "sql.assert");
        assertTrue(NonUiStepRefusals.connectionMissing("sql.exec").getMessage().contains("conn"));
    }

    @Test
    void requestAddressMissingCarriesItsKey() {
        ServiceException refusal = NonUiStepRefusals.requestAddressMissing();
        assertKey(refusal, "script.nonui.request_address_missing");
        assertTrue(refusal.getMessage().contains("url"));
    }

    @Test
    void productionBlockedCarriesTheUrl() {
        assertKey(NonUiStepRefusals.productionBlocked("https://shop.prod-demo.com/api/jobs/1"),
                "script.nonui.production_blocked", "https://shop.prod-demo.com/api/jobs/1");
    }

    @Test
    void hostNotAllowedCarriesHostAndAllowedList() {
        assertKey(NonUiStepRefusals.hostNotAllowed("other.example.com", "api.internal,*.allowed.com"),
                "script.nonui.host_not_allowed", "other.example.com", "api.internal,*.allowed.com");
    }

    @Test
    void ownerIdentityMissingCarriesItsKey() {
        assertKey(NonUiStepRefusals.ownerIdentityMissing(), "script.nonui.owner_identity_missing");
    }

    @Test
    void ownerRequiredCarriesItsKey() {
        ServiceException refusal = NonUiStepRefusals.ownerRequired();
        assertKey(refusal, "script.nonui.owner_required");
        assertTrue(refusal.getMessage().contains("project owner"));
    }
}
