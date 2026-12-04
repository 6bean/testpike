package com.sixbean.testpike.core.batch.domain.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Failure insight can only be stored on a live batch; when the batch row is
 * gone the refusal carries the stable dictionary key plus the batch id so the
 * reader-language sentence can render.
 */
class BatchInsightRefusalKeysTest {

    @Test
    void missingBatchCarriesStableKey() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForMap(anyString(), anyLong()))
                .thenThrow(new EmptyResultDataAccessException(1));

        BatchInsightServiceImpl service = new BatchInsightServiceImpl(jdbc, null, null, new ObjectMapper());

        ServiceException refusal = assertThrows(ServiceException.class, () -> service.upsert(7L, null));

        assertEquals("batch.insight.batch_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{7L}, refusal.getParams());
    }
}
