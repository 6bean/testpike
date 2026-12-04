package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The page element library and site survey refusals carry a stable dictionary
 * key plus the values they quote, so the client can render them in the user
 * language; the English sentence stays as the fallback text.
 */
class WebElementRefusalsTest {

    @Test
    void startAddressRefusalsCarryKeysAndQuotedValue() {
        ServiceException blank = WebElementRefusals.startUrlBlank();
        assertEquals("webelement.start_url.blank", blank.getMessageKey());
        assertTrue(blank.getMessage().contains("start address is empty"), blank.getMessage());

        ServiceException unrecognized = WebElementRefusals.startUrlUnrecognized("shop.example.com/orders");
        assertEquals("webelement.start_url.unrecognized", unrecognized.getMessageKey());
        assertEquals(1, unrecognized.getParams().length);
        assertEquals("shop.example.com/orders", unrecognized.getParams()[0]);

        ServiceException unusable = WebElementRefusals.startUrlUnusable("ftp:/broken");
        assertEquals("webelement.start_url.unusable", unusable.getMessageKey());
        assertEquals("ftp:/broken", unusable.getParams()[0]);
    }

    @Test
    void statusRefusalsCarryKeysAndBothStatuses() {
        ServiceException outOfRange = WebElementRefusals.statusOutOfRange(9);
        assertEquals("webelement.status.out_of_range", outOfRange.getMessageKey());
        assertEquals("9", outOfRange.getParams()[0]);

        ServiceException rejected = WebElementRefusals.statusTransitionRejected("confirmed", "confirmed");
        assertEquals("webelement.status.transition_rejected", rejected.getMessageKey());
        assertEquals(2, rejected.getParams().length);
        assertNotNull(rejected.getMessage());
    }

    @Test
    void surveyRefusalsNameTheRepairEntry() {
        ServiceException urlMissing = WebElementRefusals.surveyUrlMissing();
        assertEquals("webelement.survey.url_missing", urlMissing.getMessageKey());
        assertTrue(urlMissing.getMessage().contains("\"Page URL\""), urlMissing.getMessage());

        ServiceException projectMissing = WebElementRefusals.surveyProjectMissing();
        assertEquals("webelement.survey.project_missing", projectMissing.getMessageKey());
        assertTrue(projectMissing.getMessage().contains("project picker"), projectMissing.getMessage());
    }
}
