package com.sixbean.testpike.core.judge.domain.component;

import java.util.List;

/**
 * Persisted intake verdict for one AI-generated case.
 *
 * <p>The route code is what the review queue sorts on: 0 means the case was
 * not pre-reviewed (intake could not reach a published rubric or a signal was
 * missing), 1 means judge signals agree and the normal queue is fine, 2 means
 * a divergence was detected and a human should look at it first. Reason codes
 * are stable machine-readable identifiers rendered into human wording by the
 * front end, never parsed back from prose.</p>
 */
public record CaseIntakeVerdict(int route, List<String> reasons) {

    public static final int ROUTE_NOT_REVIEWED = 0;
    public static final int ROUTE_NORMAL = 1;
    public static final int ROUTE_PRIORITY = 2;

    public static final String REASON_NO_PUBLISHED_RUBRIC = "NO_PUBLISHED_RUBRIC";
    public static final String REASON_NO_RULE_SCORE = "NO_RULE_SCORE";
    public static final String REASON_INTAKE_ERROR = "INTAKE_ERROR";

    /** Column storage form: comma-joined codes, null when nothing diverged. */
    public String reasonsColumnValue() {
        return reasons == null || reasons.isEmpty() ? null : String.join(",", reasons);
    }
}
