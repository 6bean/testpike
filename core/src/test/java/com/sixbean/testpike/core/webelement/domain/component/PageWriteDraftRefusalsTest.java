package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the page-write draft refusals refusals: each refusal carries its stable
 * dictionary key and the offending values as positional parameters, and the
 * English fallback still names them plus a literal repair entry.
 */
class PageWriteDraftRefusalsTest {

    @Test
    void projectMissingCarriesItsKey() {
        ServiceException refusal = PageWriteDraftRefusals.projectMissing();
        assertEquals("webelement.page_write.project_missing", refusal.getMessageKey());
        assertEquals(0, refusal.getParams() == null ? 0 : refusal.getParams().length);
        assertTrue(refusal.getMessage().contains("project picker"),
                "fallback sentence must name project picker: " + refusal.getMessage());
    }

    @Test
    void profileNotFoundCarriesId() {
        assertKey(PageWriteDraftRefusals.profileNotFound(5L), "webelement.page_write.profile_not_found", "5");
        ServiceException refusal = PageWriteDraftRefusals.profileNotFound(5L);
        assertTrue(refusal.getMessage().contains("5"),
                "fallback sentence must name 5: " + refusal.getMessage());
    }

    @Test
    void noFailuresCarriesId() {
        assertKey(PageWriteDraftRefusals.noFailures(5L), "webelement.page_write.no_failures", "5");
        ServiceException refusal = PageWriteDraftRefusals.noFailures(5L);
        assertTrue(refusal.getMessage().contains("5"),
                "fallback sentence must name 5: " + refusal.getMessage());
    }

    @Test
    void failureIndexOutOfRangeCarriesIndexAndSize() {
        assertKey(PageWriteDraftRefusals.failureIndexOutOfRange(3, 1), "webelement.page_write.failure_index_out_of_range", "3", "1");
        ServiceException refusal = PageWriteDraftRefusals.failureIndexOutOfRange(3, 1);
        assertTrue(refusal.getMessage().contains("3"),
                "fallback sentence must name 3: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("1"),
                "fallback sentence must name 1: " + refusal.getMessage());
    }
}
