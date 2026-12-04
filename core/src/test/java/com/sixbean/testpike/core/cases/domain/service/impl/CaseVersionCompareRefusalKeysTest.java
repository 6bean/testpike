package com.sixbean.testpike.core.cases.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * A version comparison with an unusable id or target version must carry the
 * dictionary key plus the three submitted numbers so the refusal can name them.
 */
class CaseVersionCompareRefusalKeysTest {

    @Test
    void invalidIdsCarryStableKey() {
        CaseVersionCompareServiceImpl service = new CaseVersionCompareServiceImpl(mock(CaseService.class));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.compare(0L, null, null));

        assertEquals("case.version_compare.ids_invalid", refusal.getMessageKey());
        assertArrayEquals(new Object[]{0L, null, null}, refusal.getParams());
    }
}
