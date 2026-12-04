package com.sixbean.testpike.core.lease.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * An exhausted acquisition must refuse with a stable message key so the page can
 * say the resource is held elsewhere, while the Chinese sentence stays as the
 * readable fallback.
 */
class ResourceLeaseRefusalKeysTest {

    @Test
    void heldLeaseRefusesWithKey() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ConfigCacheHolder config = mock(ConfigCacheHolder.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        ResourceLeaseServiceImpl service = new ResourceLeaseServiceImpl(jdbc, config);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.acquire(ResourceLeaseServiceImpl.KIND_EXPLORE, "ref-1", 1L, 2L, 3L, "exec-1"));
        assertEquals("lease.resource.held_in_flight", refusal.getMessageKey());
    }
}
