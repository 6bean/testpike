package com.sixbean.testpike.core.document.domain.component.extractor;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * An upload in a format the extraction channel does not serve must refuse with
 * the stable message key and the rejected type as its parameter.
 */
class DocumentTextExtractorsRefusalKeysTest {

    private final DocumentTextExtractors extractors = new DocumentTextExtractors(List.of());

    @Test
    void unservedTypeCarriesStableKeyAndTheRejectedType() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> extractors.extract("xlsx", new byte[0]));

        assertEquals("document.extract.unsupported_type", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"xlsx"}, refusal.getParams());
    }
}
