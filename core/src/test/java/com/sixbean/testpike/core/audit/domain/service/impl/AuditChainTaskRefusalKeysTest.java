package com.sixbean.testpike.core.audit.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Reading the result of a finished chain verification needs the task row; when
 * it is gone the refusal carries the stable dictionary key plus the task id so
 * the reader-language sentence can render.
 */
class AuditChainTaskRefusalKeysTest {

    @Test
    void missingChainTaskCarriesStableKey() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class), anyLong(), anyString()))
                .thenReturn(Collections.emptyList());

        AuditChainServiceImpl service = new AuditChainServiceImpl(jdbc, null, null, null, null);

        ServiceException refusal = assertThrows(ServiceException.class, () -> service.taskResult(42L));

        assertEquals("audit.chain.task_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{42L}, refusal.getParams());
    }
}
