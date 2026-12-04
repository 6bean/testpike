package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A paged perf ledger without a scope anchor must refuse with the stable
 * message key so the sentence renders in the reader's language; the backend
 * sentence stays the fallback for older clients.
 */
class PerfLensScopeSupportRefusalKeysTest {

    private final PerfLensScopeSupport support = new PerfLensScopeSupport(null);

    @Test
    void missingAnchorCarriesStableKeyAndTheListSubject() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> support.requireAnchor(0, 0, "scenario ledger"));

        assertEquals("perf.lens.anchor_required", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"scenario ledger"}, refusal.getParams());
    }
}
