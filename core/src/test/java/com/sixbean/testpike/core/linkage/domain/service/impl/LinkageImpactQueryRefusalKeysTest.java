package com.sixbean.testpike.core.linkage.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.linkage.LinkageImpactInfo;
import com.sixbean.testpike.core.linkage.domain.component.LinkageUpstreamOwnership;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The pending-impact read refuses two shapes: an upstream kind the linkage bus
 * never registered, and an upstream row that no longer resolves to a project.
 * Both must carry a stable message key plus the values that make the sentence
 * actionable, so the panel can render the refusal in the reader's language while
 * the backend sentence stays the fallback for older clients.
 */
class LinkageImpactQueryRefusalKeysTest {

    private final NamedParameterJdbcTemplate named = mock(NamedParameterJdbcTemplate.class);
    private final LinkageUpstreamOwnership ownership = mock(LinkageUpstreamOwnership.class);
    private final LinkageImpactQueryServiceImpl service =
            new LinkageImpactQueryServiceImpl(named, ownership);

    private void pendingRowExists() {
        LinkageImpactInfo row = new LinkageImpactInfo(1L, "case->case", "case", 42L, 1,
                "case", 7L, "mark_only", 1, null, null);
        doReturn(List.of(row)).when(named)
                .query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    void unregisteredUpstreamKindCarriesKeyAndKind() {
        pendingRowExists();
        when(ownership.knows("ghost")).thenReturn(false);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.findPendingViewByUpstream("ghost", 42L));

        assertEquals("linkage.impact.upstream_kind_unsupported", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"ghost"}, refusal.getParams());
    }

    @Test
    void unresolvableUpstreamCarriesKeyAndItsIdentity() {
        pendingRowExists();
        when(ownership.knows("case")).thenReturn(true);
        when(ownership.resolve("case", 42L)).thenReturn(Optional.empty());

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.findPendingViewByUpstream("case", 42L));

        assertEquals("linkage.impact.upstream_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{"case", 42L}, refusal.getParams());
    }
}
