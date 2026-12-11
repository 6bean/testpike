package com.sixbean.testpike.core.report.domain.component;

import com.sixbean.testpike.core.apiaccess.api.dto.ApiAccessGovernanceView;
import com.sixbean.testpike.core.apiaccess.domain.component.RowOwnershipDoor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Report family bridge on the read door: the governance row names "report"/"id" and this bridge
 * turns that row id into the page's own visibility tiers — project rows through the shared
 * membership decision, global/program rows through the administrator-only sentinel.
 * Properties held here: the entity name routes, a project row passes for its member and is
 * refused for an outsider, administrator-only tiers refuse everyone but an administrator (who
 * passes), a missing row and a project row without a scope id fail closed, and a non-numeric
 * argument never reaches the database.
 */
class ReportRowProjectLookupTest {

    private static final long REPORT_ID = 701L;
    private static final long OWNING_PROJECT = 9L;
    private static final long OPERATOR = 42L;

    private NamedParameterJdbcTemplate template;
    private ReportRowProjectLookup lookup;

    @BeforeEach
    void setUp() {
        template = mock(NamedParameterJdbcTemplate.class);
        lookup = new ReportRowProjectLookup(template);
    }

    private static ApiAccessGovernanceView anchoredReportRow() {
        return new ApiAccessGovernanceView("GET /internal/report-center/{id}", true, true,
                "report detail", null, "report", "id");
    }

    @SuppressWarnings("unchecked")
    private void stubScopeRows(List<long[]> rows) {
        when(template.query(anyString(), ArgumentMatchers.<Map<String, ?>>any(),
                ArgumentMatchers.<RowMapper<long[]>>any())).thenReturn(rows);
    }

    @Test
    void entityNameRoutesTheDoorToThisBridge() {
        stubScopeRows(List.of(new long[] {1, OWNING_PROJECT}));
        RowOwnershipDoor.assertEntityNameRoutes(lookup, "report", anchoredReportRow(),
                "id", REPORT_ID, OWNING_PROJECT, OPERATOR);
    }

    @Test
    void projectRowPassesForItsMemberAndIsRefusedForAnOutsider() {
        stubScopeRows(List.of(new long[] {1, OWNING_PROJECT}));
        assertNull(RowOwnershipDoor.door(OPERATOR, true, lookup)
                        .problem(anchoredReportRow(), OPERATOR, Map.of("id", REPORT_ID)),
                "a member of the owning project sees exactly what the page shows them");
        assertNotNull(RowOwnershipDoor.door(OPERATOR, false, lookup)
                        .problem(anchoredReportRow(), OPERATOR, Map.of("id", REPORT_ID)),
                "an operator outside the owning project must be refused");
    }

    @Test
    void globalAndProgramRowsRefuseEveryNonAdministrator() {
        for (long[] adminOnlyScope : List.of(new long[] {2, 0L}, new long[] {3, 0L})) {
            stubScopeRows(List.of(adminOnlyScope));
            String problem = RowOwnershipDoor.door(OPERATOR, true, lookup)
                    .problem(anchoredReportRow(), OPERATOR, Map.of("id", REPORT_ID));
            assertNotNull(problem, "scope_type=" + adminOnlyScope[0]
                    + " is administrator-only on the page and must be refused here too");
            assertTrue(problem.contains("仅系统管理员可见"), problem);
        }
    }

    @Test
    void administratorPassesTheAdminOnlyTier() {
        stubScopeRows(List.of(new long[] {2, 0L}));
        assertNull(RowOwnershipDoor.doorWithAdministrator(OPERATOR, lookup)
                        .problem(anchoredReportRow(), OPERATOR, Map.of("id", REPORT_ID)),
                "administrators see global rows on the page, so the door lets them through");
    }

    @Test
    void missingRowIsRefusedByTheDoor() {
        stubScopeRows(List.of());
        RowOwnershipDoor.assertMissingRowIsRefused(lookup, anchoredReportRow(),
                "id", 999L, OPERATOR);
    }

    @Test
    void projectRowWithoutAScopeIdFailsClosed() {
        stubScopeRows(List.of(new long[] {1, 0L}));
        assertNull(lookup.ownerProjectIds(REPORT_ID),
                "a project row that names no project cannot be judged");
    }

    @Test
    void nonNumericArgumentNeverReachesTheDatabase() {
        RowOwnershipDoor.assertNonNumericArgumentIsInert(lookup, "abc", "7o1");
        verifyNoInteractions(template);
    }
}
