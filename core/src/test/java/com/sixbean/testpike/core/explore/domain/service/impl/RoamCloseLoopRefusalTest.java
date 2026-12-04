package com.sixbean.testpike.core.explore.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.aichat.domain.service.SystemDraftService;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.config.domain.component.SystemConfigReader;
import com.sixbean.testpike.core.explore.domain.component.RoamAnomalyLedger;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Roam close-loop refusals must carry the stable message key so the close-list
 * page can render them in the reader's language while the backend sentence
 * stays the fallback.
 */
class RoamCloseLoopRefusalTest {

    private final NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);

    private final RoamCloseLoopServiceImpl service = new RoamCloseLoopServiceImpl(
            mock(RoamAnomalyLedger.class),
            mock(SystemDraftService.class),
            mock(CaseService.class),
            named,
            mock(ObjectMapper.class),
            mock(SystemConfigReader.class));

    @Test
    void unknownRunCarriesStableKeyWithRunId() {
        when(named.queryForList(anyString(), any(SqlParameterSource.class)))
                .thenReturn(List.of());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.raiseDefectDrafts(11L, 4242L));

        assertEquals("explore.closeLoop.run_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{4242L}, refusal.getParams());
    }

    @Test
    void missingColumnCarriesStableKeyWithColumnName() {
        when(named.queryForList(anyString(), any(SqlParameterSource.class)))
                .thenReturn(List.of(Map.of("id", 9L)));

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.runOfSession(77L));

        assertEquals("explore.closeLoop.column_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"project_id"}, refusal.getParams());
    }
}
