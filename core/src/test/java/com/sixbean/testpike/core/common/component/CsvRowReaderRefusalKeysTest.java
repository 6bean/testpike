package com.sixbean.testpike.core.common.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * An unclosed quote in a CSV payload must carry the dictionary key and the
 * physical line number so the refusal can point at the broken row.
 */
class CsvRowReaderRefusalKeysTest {

    @Test
    void unclosedQuoteCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> CsvRowReader.read("a,b\n\"unclosed", "see the upload page"));

        assertEquals("common.csv.unclosed_quote", refusal.getMessageKey());
        assertArrayEquals(new Object[]{2}, refusal.getParams());
    }
}
