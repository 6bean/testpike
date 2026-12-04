package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the case filter refusals: every rejected filter
 * value carries a stable dictionary key (so the interface layer renders it in
 * the user's language) plus the offending value as a positional parameter,
 * while the English sentence stays as the fallback and still names that value.
 */
class CaseFilterRefusalsTest {

    @Test
    void allProjectsForbiddenCarriesItsKey() {
        ServiceException refusal = CaseFilterRefusals.allProjectsForbidden();
        assertKey(refusal, "case.filters.all_projects_forbidden");
        assertEquals(BizErrorCode.FORBIDDEN, refusal.getCode());
        assertTrue(refusal.getMessage().contains("role management"));
    }

    @Test
    void evidenceGradeNamesTheValue() {
        ServiceException refusal = CaseFilterRefusals.evidenceGradeUnsupported(5);
        assertKey(refusal, "case.filters.evidence_grade_unsupported", 5);
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void sourceFacetNamesTheValue() {
        ServiceException refusal = CaseFilterRefusals.sourceFacetUnsupported("unknown");
        assertKey(refusal, "case.filters.source_facet_unsupported", "unknown");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }

    @Test
    void automationTargetNamesTheValue() {
        ServiceException refusal = CaseFilterRefusals.automationTargetUnsupported("ios");
        assertKey(refusal, "case.filters.automation_target_unsupported", "ios");
        assertEquals(BizErrorCode.VALIDATION_ERROR, refusal.getCode());
    }
}
