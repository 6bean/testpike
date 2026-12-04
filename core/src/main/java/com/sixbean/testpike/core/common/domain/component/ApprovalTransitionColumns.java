package com.sixbean.testpike.core.common.domain.component;

import com.sixbean.testpike.common.approval.ApprovalStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/**
 * Builds the status-dependent part of an approval transition UPDATE so the SKILL and tool
 * services keep one implementation of the same rule.
 *
 * <p>Each caller passes its own {@code UPDATE <table> SET status = :target, version = version + 1,
 * updated_at = now()} builder plus the shared parameters ({@code target}/{@code id}/
 * {@code expected}); this appender adds the columns and parameters that depend on the target
 * status, and the caller closes the statement with its own WHERE clause.</p>
 */
public final class ApprovalTransitionColumns {

    private ApprovalTransitionColumns() {
    }

    /**
     * Appends approval columns for the target status and registers their parameters.
     *
     * @param sql          statement builder already carrying the base SET clause
     * @param target       status code the entity moves to
     * @param params       parameters shared with the statement
     * @param operatorId   approver recorded when the target is published
     * @param rejectReason reason recorded when the target is rejected
     */
    public static void append(StringBuilder sql, int target, MapSqlParameterSource params,
                              Long operatorId, String rejectReason) {
        if (target == ApprovalStatus.PUBLISHED.code()) {
            sql.append(", approved_by = :operatorId, approved_at = now(), reject_reason = NULL");
            params.addValue("operatorId", operatorId);
        } else if (target == ApprovalStatus.REJECTED.code()) {
            sql.append(", reject_reason = :reason");
            params.addValue("reason", rejectReason);
        } else if (target == ApprovalStatus.PENDING_APPROVAL.code()) {
            sql.append(", reject_reason = NULL");
        }
    }
}
