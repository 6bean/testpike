package com.sixbean.testpike.core.linkage.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * Change-linkage edge refusals must carry the stable message key so the impact
 * panels can render them in the reader's language while the backend sentence
 * stays the fallback for older clients.
 */
class ChangeLinkageRefusalKeysTest {

    private final ChangeLinkageEdgeServiceImpl service =
            new ChangeLinkageEdgeServiceImpl(mock(NamedParameterJdbcTemplate.class));

    @Test
    void missingEdgeOnLookupCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.findByEdgeKey("case->plan_case"));

        assertEquals("linkage.edge.notFound", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"case->plan_case"}, refusal.getParams());
    }

    @Test
    void missingEdgeOnDisableCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.disable("case->plan_case"));

        assertEquals("linkage.edge.disableNotFound", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"case->plan_case"}, refusal.getParams());
    }
}
