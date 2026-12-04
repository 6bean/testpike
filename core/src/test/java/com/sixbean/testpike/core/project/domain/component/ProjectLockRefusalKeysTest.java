package com.sixbean.testpike.core.project.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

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
 * Locking a project row that no longer exists must carry a stable message key
 * and the project id so the caller can render the sentence in the reader's
 * language while the backend wording stays the fallback.
 */
class ProjectLockRefusalKeysTest {

    private final NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);
    private final ProjectLockSupport support = new ProjectLockSupport(named);

    @Test
    void missingProjectCarriesKeyAndItsId() {
        when(named.queryForList(anyString(), any(MapSqlParameterSource.class), eq(Long.class)))
                .thenReturn(List.of());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> support.lockProjectOrThrow(31L));

        assertEquals("project.lock.project_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{31L}, refusal.getParams());
    }
}
