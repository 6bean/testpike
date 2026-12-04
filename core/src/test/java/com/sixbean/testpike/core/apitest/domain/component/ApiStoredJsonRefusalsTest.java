package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the stored-JSON column gate: every refusal
 * carries its dictionary key, the validating business code, a fallback
 * sentence naming the field and its repair entry, and the positional params
 * the locale sentence interpolates. The gate itself must surface those keys
 * through both the normalize and the re-parse paths.
 */
class ApiStoredJsonRefusalsTest {

    @Test
    void notJsonNamesFieldAndCurrentValue() {
        ServiceException e = ApiStoredJsonRefusals.notJson("request headers", "{broken");
        assertEquals("apitest.storedJson.notJson", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("request headers"), "field named: " + e.getMessage());
        assertTrue(e.getMessage().contains("{broken"), "current value echoed: " + e.getMessage());
        assertTrue(e.getMessage().contains(ApiStoredJsonRefusals.API_TEST_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertNotNull(e.getParams());
        assertEquals(2, e.getParams().length);
        assertEquals("request headers", e.getParams()[0]);
        assertEquals("{broken", e.getParams()[1]);
    }

    @Test
    void arrayRequiredNamesFieldAndArrayForm() {
        ServiceException e = ApiStoredJsonRefusals.arrayRequired("assertions");
        assertEquals("apitest.storedJson.arrayRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("assertions"), "field named: " + e.getMessage());
        assertTrue(e.getMessage().contains("array"), "expected shape named: " + e.getMessage());
        assertTrue(e.getMessage().contains(ApiStoredJsonRefusals.API_TEST_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertEquals(1, e.getParams().length);
        assertEquals("assertions", e.getParams()[0]);
    }

    @Test
    void objectRequiredNamesFieldAndObjectForm() {
        ServiceException e = ApiStoredJsonRefusals.objectRequired("auth config");
        assertEquals("apitest.storedJson.objectRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("auth config"), "field named: " + e.getMessage());
        assertTrue(e.getMessage().contains("object"), "expected shape named: " + e.getMessage());
        assertEquals(1, e.getParams().length);
        assertEquals("auth config", e.getParams()[0]);
    }

    @Test
    void unreadableNamesFieldAndOutcome() {
        ServiceException e = ApiStoredJsonRefusals.unreadable("loop config");
        assertEquals("apitest.storedJson.unreadable", e.getMessageKey());
        assertTrue(e.getMessage().contains("loop config"), "field named: " + e.getMessage());
        assertTrue(e.getMessage().contains("not completed"), "outcome stated: " + e.getMessage());
        assertEquals(1, e.getParams().length);
    }

    @Test
    void gateSurfacesKeysOnBothPaths() {
        ServiceException malformed = assertThrows(ServiceException.class,
                () -> ApiStoredJsonContract.normalize("[1,", "[]", "request headers", true));
        assertEquals("apitest.storedJson.notJson", malformed.getMessageKey());

        ServiceException wrongShape = assertThrows(ServiceException.class,
                () -> ApiStoredJsonContract.normalize("{\"a\":1}", "[]", "assertions", true));
        assertEquals("apitest.storedJson.arrayRequired", wrongShape.getMessageKey());

        ServiceException brokenRead = assertThrows(ServiceException.class,
                () -> ApiStoredJsonContract.read("not-json", "auth config"));
        assertEquals("apitest.storedJson.unreadable", brokenRead.getMessageKey());
    }
}
