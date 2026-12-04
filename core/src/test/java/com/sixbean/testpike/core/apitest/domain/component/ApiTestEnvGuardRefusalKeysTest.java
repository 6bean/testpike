package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A run may only borrow an environment profile of its own project; the refusal
 * carries the stable dictionary key plus the selected profile and the owning
 * project so the reader-language sentence can render.
 */
class ApiTestEnvGuardRefusalKeysTest {

    @Test
    void crossProjectEnvironmentCarriesStableKey() {
        NamedParameterJdbcTemplate namedJdbc = mock(NamedParameterJdbcTemplate.class);
        List<Long> foreignOwner = Collections.singletonList(2L);
        when(namedJdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(foreignOwner);

        ApiTestEnvGuard guard = new ApiTestEnvGuard(namedJdbc);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> guard.requireSameProject(99L, 1L));

        assertEquals("apitest.env.project_mismatch", refusal.getMessageKey());
        assertArrayEquals(new Object[]{99L, 1L}, refusal.getParams());
    }
}
