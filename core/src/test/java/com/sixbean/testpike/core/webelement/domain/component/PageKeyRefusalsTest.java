package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the page-ledger page key: every refusal must
 * carry its dictionary key, the validating business code, a fallback sentence
 * that names the offending input and the repair entry, and the positional
 * params the locale sentence interpolates.
 */
class PageKeyRefusalsTest {

    @Test
    void urlRequiredNamesFieldAndEntry() {
        ServiceException e = PageKeyRefusals.urlRequired();
        assertEquals("webElement.pageKey.url_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains(PageKeyRefusals.PAGE_LIBRARY_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertTrue(e.getMessage().contains(PageKeyRefusals.EXAMPLE_URL),
                "example shown: " + e.getMessage());
    }

    @Test
    void schemeRequiredCarriesCurrentValue() {
        ServiceException e = PageKeyRefusals.schemeRequired("example.com/order");
        assertEquals("webElement.pageKey.scheme_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("example.com/order"),
                "offending input named: " + e.getMessage());
        assertTrue(e.getMessage().contains(PageKeyRefusals.PAGE_LIBRARY_ENTRY),
                "repair entry quoted: " + e.getMessage());
        assertEquals(1, e.getParams().length);
        assertEquals("example.com/order", e.getParams()[0]);
    }

    @Test
    void hostRequiredCarriesCurrentValue() {
        ServiceException e = PageKeyRefusals.hostRequired("https:///order/list");
        assertEquals("webElement.pageKey.host_required", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("https:///order/list"),
                "offending input named: " + e.getMessage());
        assertEquals(1, e.getParams().length);
        assertEquals("https:///order/list", e.getParams()[0]);
    }

    @Test
    void portInvalidCarriesCurrentValue() {
        ServiceException e = PageKeyRefusals.portInvalid("https://example.com:abc/order");
        assertEquals("webElement.pageKey.port_invalid", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertTrue(e.getMessage().contains("https://example.com:abc/order"),
                "offending input named: " + e.getMessage());
        assertTrue(e.getMessage().contains(":8080"), "example port shown: " + e.getMessage());
        assertEquals(1, e.getParams().length);
        assertEquals("https://example.com:abc/order", e.getParams()[0]);
    }
}
