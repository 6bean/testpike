package com.sixbean.testpike.core.project.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.common.domain.component.ProjectOwners;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.monitor.domain.service.MonitorEpisodeService;
import com.sixbean.testpike.core.notification.domain.service.NotificationService;
import com.sixbean.testpike.core.project.domain.component.EnvCertProber;
import com.sixbean.testpike.core.project.domain.component.EnvTlsSupport;
import com.sixbean.testpike.core.project.domain.component.TlsAwareHttpSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Reading the health of a project environment that no longer exists must carry a
 * stable message key and the environment id so the caller can render the sentence
 * in the reader's language while the backend wording stays the fallback.
 */
class EnvHealthRefusalKeysTest {

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final EnvHealthServiceImpl service = new EnvHealthServiceImpl(
            jdbcTemplate,
            mock(ConfigService.class),
            mock(NotificationService.class),
            mock(ProjectOwners.class),
            mock(AuditLogService.class),
            new ObjectMapper(),
            mock(EnvTlsSupport.class),
            mock(EnvCertProber.class),
            mock(TlsAwareHttpSupport.class),
            mock(MonitorEpisodeService.class));

    @Test
    void missingEnvironmentCarriesKeyAndItsId() {
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of());

        ServiceException refusal = assertThrows(ServiceException.class, () -> service.getHealth(77L));

        assertEquals("env.health.env_missing", refusal.getMessageKey());
        assertArrayEquals(new Object[]{77L}, refusal.getParams());
    }
}
