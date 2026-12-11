package com.sixbean.testpike.core.reportcenter.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.apiaccess.domain.component.ApiAccessRowOwnership;
import com.sixbean.testpike.core.apiaccess.domain.component.RowProjectLookup;
import com.sixbean.testpike.core.notification.domain.component.AdminAlertRecipients;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportQuery;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Page-contract refusal tiers for the report-center list door.
 *
 * <p>The page chain (admin ReportCenterAdminServiceImpl.list) refuses a scope-less, lens-less
 * cross-project report list to non-administrators, guards an explicit scope through project
 * membership, and lets a program lens fall through to the visible-project intersection inside
 * core. This door reproduces exactly those tiers on the shared membership decision
 * (ApiAccessRowOwnership.membershipProblem) so the dialog door can never see a wider range
 * than the page. Assertions compare against the shared decision's own output instead of
 * copied strings — one rule, one source.
 *
 * <p>Real dev database, no mocks: the membership and administrator axes come from the live
 * tables the door itself consults. Stranger ids are far outside any seeded user range, so the
 * refusals are deterministic without fixture users; no rows are written or deleted here.
 */
@SpringBootTest(classes = CoreApplication.class)
class ReportCenterListScopeDoorTest {

    private static final long STRANGER_OPERATOR = 987_654_321L;
    private static final long STRANGER_OPERATOR_B = 987_654_322L;

    @Autowired
    private ReportCenterListScopeDoor door;

    @Autowired
    private ApiAccessRowOwnership rowOwnership;

    @Autowired
    private AdminAlertRecipients adminAlertRecipients;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private ReportQuery listQuery(Long scopeId, long programId) {
        return new ReportQuery(1, 20, null, null, scopeId, null, null, null, null, programId);
    }

    private long anyLiveProjectId() {
        return Long.valueOf(jdbcTemplate.queryForObject(
                "select id from tp_project order by id limit 1", Long.class));
    }

    @Test
    void scopelessUnlensedListRefusesAnOperatorOutsideTheAdminSet() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> door.guardListRead(listQuery(null, 0L), STRANGER_OPERATOR));
        assertEquals(rowOwnership.membershipProblem(RowProjectLookup.ADMIN_ONLY_ROW, STRANGER_OPERATOR),
                error.getMessage(),
                "the cross-project refusal must ride the shared membership decision, not a copy");
    }

    @Test
    void scopedListRefusesAnOperatorOutsideTheNamedProject() {
        long projectId = anyLiveProjectId();
        ServiceException error = assertThrows(ServiceException.class,
                () -> door.guardListRead(listQuery(projectId, 0L), STRANGER_OPERATOR_B));
        assertEquals(rowOwnership.membershipProblem(List.of(projectId), STRANGER_OPERATOR_B),
                error.getMessage(),
                "the scoped refusal must ride the same single-source membership decision");
    }

    @Test
    void administratorsPassEveryRefusalTier() {
        long admin = adminAlertRecipients.adminUserIds().get(0);
        assertDoesNotThrow(() -> door.guardListRead(listQuery(null, 0L), admin));
        assertDoesNotThrow(() -> door.guardListRead(listQuery(anyLiveProjectId(), 0L), admin));
    }

    @Test
    void programLensReadsStayOnTheServiceLensFilter() {
        // A lens without an explicit scope is narrowed inside the service through the same
        // visible-project source the page uses; the door must not add a refusal on top of it.
        assertDoesNotThrow(() -> door.guardListRead(listQuery(null, 987_654_321L), STRANGER_OPERATOR));
    }

    @Test
    void missingOperatorRefusesTheCrossProjectRead() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> door.guardListRead(listQuery(null, 0L), null));
        assertEquals(rowOwnership.membershipProblem(RowProjectLookup.ADMIN_ONLY_ROW, null),
                error.getMessage(),
                "an undetermined operator keeps the shared no-operator refusal");
    }
}
