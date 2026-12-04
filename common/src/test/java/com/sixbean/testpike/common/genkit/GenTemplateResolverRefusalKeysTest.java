package com.sixbean.testpike.common.genkit;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Template-argument refusals must carry the stable message key plus the values
 * the reader-language sentence interpolates; the backend sentence stays the
 * fallback for callers that do not render keys.
 */
class GenTemplateResolverRefusalKeysTest {

    @Test
    void malformedArgumentCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> GenTemplateResolver.parseArgs("bareword"));

        assertEquals("genkit.template.argNotPair", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"bareword"}, refusal.getParams());
    }

    @Test
    void nonNumericSeedCarriesStableKey() {
        List<Map<String, Object>> seeds = new ArrayList<>();
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> GenTemplateResolver.resolve("${gen.nonce(seed=abc)}", seeds));

        assertEquals("genkit.registry.seedNotNumeric", refusal.getMessageKey());
    }
}
