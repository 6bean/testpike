package com.sixbean.testpike.core.rbac.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.rbac.api.dto.RoleInfo;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Deleting a role that still has user assignments must carry a stable message
 * key and the role name plus the assignment count so the caller can render the
 * sentence in the reader's language while the backend wording stays the
 * fallback.
 */
class RoleInUseRefusalKeysTest {

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final RoleServiceImpl service = new RoleServiceImpl(jdbcTemplate);

    @Test
    void roleStillAssignedCarriesKeyNameAndCount() {
        RoleInfo custom = new RoleInfo(9L, "Auditor", "auditor", null, 1, 1, 0, LocalDateTime.now());
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(custom));
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), any(Object[].class)))
                .thenReturn(4L);

        ServiceException refusal = assertThrows(ServiceException.class, () -> service.delete(9L));

        assertEquals("rbac.role.in_use", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"Auditor", 4L}, refusal.getParams());
    }
}
