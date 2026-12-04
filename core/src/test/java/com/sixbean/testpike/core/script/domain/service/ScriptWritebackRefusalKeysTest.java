package com.sixbean.testpike.core.script.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.audit.domain.service.AuditLogService;
import com.sixbean.testpike.core.cases.api.dto.CaseInfo;
import com.sixbean.testpike.core.cases.domain.component.CaseStatus;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.script.api.dto.ScriptWritebackInput;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Writing a script back from outside the platform must refuse an approved case
 * before any write, and the refusal must carry the stable message key plus the
 * case id so the reader is told which case to send back for changes.
 */
class ScriptWritebackRefusalKeysTest {

    private final CaseService caseService = mock(CaseService.class);
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final ScriptWritebackServiceImpl service = new ScriptWritebackServiceImpl(
            caseService,
            mock(ScriptService.class),
            mock(AuditLogService.class),
            jdbcTemplate,
            mock(ApplicationEventPublisher.class));

    @Test
    void approvedCaseCarriesStableKeyAndCaseId() {
        CaseInfo approved = mock(CaseInfo.class);
        when(approved.status()).thenReturn(CaseStatus.APPROVED.code());
        when(approved.id()).thenReturn(42L);
        when(caseService.get(42L)).thenReturn(approved);

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.writeback(new ScriptWritebackInput(42L, "v2", "{}", null, null, 7L)));

        assertEquals("script.writeback.case_approved", refusal.getMessageKey());
        assertArrayEquals(new Object[]{42L}, refusal.getParams());
    }
}
