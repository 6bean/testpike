package com.sixbean.testpike.core.cases.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A flow guide asked for a case that is gone must carry the dictionary key and
 * the requested id so the reader-language sentence can name the missing case.
 */
class CaseFlowGuideRefusalKeysTest {

    @Test
    void missingCaseCarriesStableKey() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object.class))).thenReturn(Collections.emptyList());

        CaseFlowGuideServiceImpl service = new CaseFlowGuideServiceImpl(jdbc);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.guide(77L));

        assertEquals("case.flow.case_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{77L}, refusal.getParams());
    }
}
