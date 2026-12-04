package com.sixbean.testpike.core.tool.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.tool.domain.component.ToolAccessGate;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The tool-function assembly read refuses a project id that no longer resolves
 * to a project row. The refusal must carry a stable message key and the id so
 * the caller can render the sentence in the reader's language while the backend
 * wording stays the fallback for older clients.
 */
class ToolFcAssemblyRefusalKeysTest {

    private final NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);
    private final ToolAccessGate accessGate = mock(ToolAccessGate.class);
    private final ToolFcAssemblyServiceImpl service =
            new ToolFcAssemblyServiceImpl(named, accessGate);

    @Test
    void missingProjectCarriesKeyAndItsId() {
        when(named.queryForObject(anyString(), any(SqlParameterSource.class), eq(Integer.class)))
                .thenReturn(0);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.getAssemblyItems(42L));

        assertEquals("tool.assembly.project_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{42L}, refusal.getParams());
    }
}
