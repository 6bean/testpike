package com.sixbean.testpike.common.util;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Cross-project comparison refusals carry the stable message key so the UI can
 * render the sentence in the reader's language; the backend sentence stays the
 * fallback.
 */
class CompareIdsValidatorRefusalKeysTest {

    @Test
    void emptySelectionCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> CompareIdsValidator.validate(List.of()));

        assertEquals("compare.ids.required", refusal.getMessageKey());
        // RefusalKey normalizes a parameterless key to an empty parameter array,
        // so the reader-side renderer never has to handle a null bag.
        assertNotNull(refusal.getParams());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void overLimitSelectionCarriesStableKey() {
        List<Long> ids = LongStream.rangeClosed(1, CompareIdsValidator.MAX_PROJECTS + 1).boxed().toList();

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> CompareIdsValidator.validate(ids));

        assertEquals("compare.ids.overLimit", refusal.getMessageKey());
        assertArrayEquals(new Object[]{CompareIdsValidator.MAX_PROJECTS, ids.size()}, refusal.getParams());
    }
}
