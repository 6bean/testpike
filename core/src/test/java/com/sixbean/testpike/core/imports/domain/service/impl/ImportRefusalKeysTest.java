package com.sixbean.testpike.core.imports.domain.service.impl;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.imports.domain.component.CaseExcelParser;
import com.sixbean.testpike.core.imports.domain.component.RequirementExcelParser;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.requirement.domain.service.RequirementService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/**
 * Existing-data import refusals must carry the stable message key so the import
 * dialog can render them in the reader's language while the backend sentence
 * stays the fallback.
 */
class ImportRefusalKeysTest {

    private final ImportServiceImpl service = new ImportServiceImpl(
            mock(CaseExcelParser.class),
            mock(RequirementExcelParser.class),
            mock(CaseService.class),
            mock(RequirementService.class),
            mock(ProjectService.class),
            mock(JdbcTemplate.class));

    @Test
    void retryWithoutRowsCarriesStableKey() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.retryFailedCases(1L, 2L, new byte[0], "cases.xlsx", 1, List.of()));

        assertEquals("import.retry.emptyRows", refusal.getMessageKey());
        assertEquals(0, refusal.getParams().length);
    }

    @Test
    void unsupportedTargetStatusCarriesStableKeyWithValue() {
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> service.importCases(1L, 2L, new byte[0], "cases.xlsx", 2));

        assertEquals("import.status.unsupported", refusal.getMessageKey());
        assertArrayEquals(new Object[]{2}, refusal.getParams());
    }
}
