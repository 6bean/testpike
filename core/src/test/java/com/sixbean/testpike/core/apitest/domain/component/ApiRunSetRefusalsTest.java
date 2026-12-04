package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stable message-key contract for the collection-run ledger door: every refusal
 * must carry its dictionary key, the positional values the locale sentence
 * interpolates, the business code that drives the http status, and a fallback
 * sentence that still names the offending input and the repair entry.
 */
class ApiRunSetRefusalsTest {

    private static Object[] paramsOf(ServiceException e) {
        return e.getParams() == null ? new Object[0] : e.getParams();
    }

    @Test
    void collectionRequiredCarriesKeyAndEntry() {
        ServiceException e = ApiRunSetRefusals.collectionRequired();
        assertEquals("apitest.runSet.err.collectionRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertEquals(0, paramsOf(e).length);
        assertTrue(e.getMessage().contains(ApiRunSetRefusals.API_TEST_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void collectionEmptyCarriesKeyAndEntry() {
        ServiceException e = ApiRunSetRefusals.collectionEmpty();
        assertEquals("apitest.runSet.err.collectionEmpty", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertEquals(0, paramsOf(e).length);
        assertTrue(e.getMessage().contains("no requests"), "cause named: " + e.getMessage());
    }

    @Test
    void closureCollectionRequiredCarriesKey() {
        ServiceException e = ApiRunSetRefusals.closureCollectionRequired();
        assertEquals("apitest.runSet.err.closureCollectionRequired", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertEquals(0, paramsOf(e).length);
    }

    @Test
    void closureRequestRequiredEchoesSubmittedId() {
        ServiceException e = ApiRunSetRefusals.closureRequestRequired(null);
        assertEquals("apitest.runSet.err.closureRequestRequired", e.getMessageKey());
        assertArrayEquals(new Object[]{"empty"}, paramsOf(e));
        assertTrue(e.getMessage().contains("requestId=empty"), "submitted value echoed: " + e.getMessage());

        ServiceException sized = ApiRunSetRefusals.closureRequestRequired(42L);
        assertArrayEquals(new Object[]{"42"}, paramsOf(sized));
        assertTrue(sized.getMessage().contains("requestId=42"), "submitted value echoed: " + sized.getMessage());
    }

    @Test
    void modeInvalidEchoesOffendingModeAndNamesSelector() {
        ServiceException e = ApiRunSetRefusals.modeInvalid("STOP_ON_ERROR");
        assertEquals("apitest.runSet.err.modeInvalid", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertArrayEquals(new Object[]{"STOP_ON_ERROR"}, paramsOf(e));
        assertTrue(e.getMessage().contains("STOP_ON_ERROR"), "offending mode echoed: " + e.getMessage());
        assertTrue(e.getMessage().contains("\"Interruption mode\" selector"),
                "repair selector quoted: " + e.getMessage());

        ServiceException blank = ApiRunSetRefusals.modeInvalid(null);
        assertArrayEquals(new Object[]{"empty"}, paramsOf(blank));
    }

    @Test
    void snapshotInvalidJsonNamesTheEntryAndRebuild() {
        ServiceException e = ApiRunSetRefusals.snapshotInvalidJson();
        assertEquals("apitest.runSet.err.snapshotInvalidJson", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertEquals(0, paramsOf(e).length);
        assertTrue(e.getMessage().contains(ApiRunSetRefusals.API_TEST_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void snapshotNotArrayNamesTheEntryAndShape() {
        ServiceException e = ApiRunSetRefusals.snapshotNotArray();
        assertEquals("apitest.runSet.err.snapshotNotArray", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.VALIDATION_ERROR), e.getCode());
        assertEquals(0, paramsOf(e).length);
        assertTrue(e.getMessage().contains("array"), "expected shape named: " + e.getMessage());
        assertTrue(e.getMessage().contains(ApiRunSetRefusals.API_TEST_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }

    @Test
    void runSetNotFoundCarriesIdAndEntry() {
        ServiceException e = ApiRunSetRefusals.runSetNotFound(77L);
        assertEquals("apitest.runSet.err.runSetNotFound", e.getMessageKey());
        assertEquals(Integer.valueOf(BizErrorCode.NOT_FOUND), e.getCode());
        assertArrayEquals(new Object[]{77L}, paramsOf(e));
        assertTrue(e.getMessage().contains("run set id= 77"), "record echoed: " + e.getMessage());
        assertTrue(e.getMessage().contains(ApiRunSetRefusals.RUN_HISTORY_ENTRY),
                "repair entry quoted: " + e.getMessage());
    }
}
