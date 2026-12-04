package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.lease.domain.service.ResourceLeaseService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * An executor row that vanished mid-drain must be refused with the stable
 * message key plus the executor id, so the scale-in dialog can render the
 * sentence in the reader's language while the Chinese text stays the fallback.
 */
class ExecutorDrainCoordinatorRefusalTest {

    private static final long EXECUTOR = 7007L;

    private final ResourceLeaseService leaseService = mock(ResourceLeaseService.class);
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final ExecutorDrainCoordinator coordinator =
            new ExecutorDrainCoordinator(leaseService, jdbc);

    @Test
    void beginDrainOnAbsentExecutorCarriesStableKeyWithId() {
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Integer.class)))
                .thenReturn(0);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> coordinator.beginDrain(EXECUTOR, "cmd:1"));

        assertEquals("executor.drain.executor_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{EXECUTOR}, refusal.getParams());
    }

    @Test
    void drainStateOnAbsentExecutorCarriesStableKeyWithId() {
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(ResultSetExtractor.class)))
                .thenReturn(null);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> coordinator.drainState(EXECUTOR));

        assertEquals("executor.drain.state_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{EXECUTOR}, refusal.getParams());
    }
}
