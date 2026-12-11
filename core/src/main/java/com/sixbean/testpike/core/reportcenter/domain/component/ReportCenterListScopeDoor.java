package com.sixbean.testpike.core.reportcenter.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.apiaccess.domain.component.ApiAccessRowOwnership;
import com.sixbean.testpike.core.apiaccess.domain.component.RowProjectLookup;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportQuery;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Refusal door for the report-center list read, mirroring the page contract inside core.
 *
 * <p>The page chain refuses a scope-less, lens-less cross-project list to non-administrators,
 * guards an explicit scope through project membership, and lets a program lens fall through to
 * the visible-project intersection computed inside the service. The dialog door reaches the same
 * internal endpoint without the admin-layer gate, so this component re-applies those three tiers
 * here — every refusal rides the shared membership decision (ApiAccessRowOwnership) so the two
 * paths can never drift apart.
 *
 * <p>Placed on the controller rather than the service method: the service keeps a trusted
 * system-level entry for scheduled sweeps (the operator-less list overload), while every
 * request that carries a natural person — page bridge and dialog door alike — passes through
 * this guard before any row leaves the table.
 */
@Component
public class ReportCenterListScopeDoor {

    private final ApiAccessRowOwnership rowOwnership;

    public ReportCenterListScopeDoor(ApiAccessRowOwnership rowOwnership) {
        this.rowOwnership = rowOwnership;
    }

    /**
     * Rejects a list read whose caller may not see the addressed range; null return means pass.
     */
    public void guardListRead(ReportQuery query, Long operatorId) {
        String problem = refusalProblem(query, operatorId);
        if (problem != null) {
            throw new ServiceException(problem, BizErrorCode.FORBIDDEN);
        }
    }

    /**
     * The page-shaped three tiers: explicit scope = membership, no scope without a lens =
     * administrators only, lens reads = decided by the service-side visible-project intersection.
     */
    private String refusalProblem(ReportQuery query, Long operatorId) {
        if (query.scopeId() != null) {
            return rowOwnership.membershipProblem(List.of(query.scopeId()), operatorId);
        }
        if (query.programId() <= 0) {
            return rowOwnership.membershipProblem(RowProjectLookup.ADMIN_ONLY_ROW, operatorId);
        }
        return null;
    }
}
