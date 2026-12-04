package com.sixbean.testpike.core.mcp.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.notification.domain.component.AdminAlertRecipients;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Token usage lookups refuse two cases: an unknown token id and a token owned
 * by somebody else. Both refusals must carry stable message keys so the usage
 * dialog renders them in the reader's language while the backend sentence stays
 * the fallback. JDBC and the admin recipient lookup are infrastructure edges and
 * are stubbed here; the refusal shape itself is the subject under test.
 */
class McpTokenUsageRefusalKeysTest {

    private final NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);

    private final AdminAlertRecipients adminAlertRecipients = mock(AdminAlertRecipients.class);

    private final McpTokenUsageServiceImpl service =
            new McpTokenUsageServiceImpl(named, adminAlertRecipients);

    @Test
    void unknownTokenCarriesStableKeyWithTokenId() {
        when(named.queryForList(anyString(), any(SqlParameterSource.class), eq(Long.class)))
                .thenReturn(List.of());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.usage(42L, 7L));

        assertEquals("mcp.token.usage_not_found", refusal.getMessageKey());
        assertArrayEquals(new Object[]{42L}, refusal.getParams());
    }

    @Test
    void foreignTokenCarriesStableKeyWithoutParams() {
        when(named.queryForList(anyString(), any(SqlParameterSource.class), eq(Long.class)))
                .thenReturn(List.of(9L));
        when(adminAlertRecipients.adminUserIds()).thenReturn(List.of());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.usage(42L, 7L));

        assertEquals("mcp.token.usage_foreign_owner", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }
}
