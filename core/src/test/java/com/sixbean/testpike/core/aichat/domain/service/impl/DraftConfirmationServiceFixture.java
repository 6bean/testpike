package com.sixbean.testpike.core.aichat.domain.service.impl;

import com.sixbean.testpike.core.aichat.api.dto.ChatSessionInfo;
import com.sixbean.testpike.core.aichat.domain.component.DraftConfirmTokenStore;
import com.sixbean.testpike.core.aichat.domain.component.DraftProjectAnchor;
import com.sixbean.testpike.core.aichat.domain.component.DraftQueueRenewalPolicy;
import com.sixbean.testpike.core.aichat.domain.service.ChatSessionService;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.behavior.domain.component.BehaviorOutcomeIntake;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Shared L2 wiring for draft-confirmation service tests: one identical mock
 * graph for every confirmation-door test class, so constructing the service
 * never drifts between suites (single source for the second consumer rule).
 */
final class DraftConfirmationServiceFixture {

    final JdbcTemplate jdbcTemplate;
    final NamedParameterJdbcTemplate named;
    final ChatSessionService sessionService;
    final DraftConfirmationServiceImpl service;

    DraftConfirmationServiceFixture() {
        jdbcTemplate = mock(JdbcTemplate.class);
        named = mock(NamedParameterJdbcTemplate.class);
        sessionService = mock(ChatSessionService.class);
        service = new DraftConfirmationServiceImpl(jdbcTemplate, named, sessionService,
                mock(com.sixbean.testpike.core.project.domain.service.ProjectAccessService.class),
                mock(com.sixbean.testpike.core.rbac.domain.service.RoleService.class),
                mock(DraftConfirmTokenStore.class),
                mock(AuditLogService.class),
                mock(BehaviorOutcomeIntake.class),
                mock(DraftQueueRenewalPolicy.class),
                mock(com.sixbean.testpike.core.linkage.domain.service
                        .LinkageImpactConsumptionService.class),
                new DraftProjectAnchor(sessionService),
                List.of());
        // Session 5 owned by user 9: the canonical owner pair every
        // confirmation-door suite stubs identically.
        when(sessionService.requireOwned(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(new ChatSessionInfo(5L, 77L, 9L, "t", 0, null, 1, 0L, 0L));
    }
}
