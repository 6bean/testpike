package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.core.config.domain.service.ConfigService;

import java.util.ArrayList;
import java.util.List;

/**
 * Single source of the review-overdue rule (config key review.timeout-hours).
 * The dashboard badge count and the case list armed with overdueOnly both read
 * this component, so clicking the badge lands on exactly the rows it counted -
 * a divergent list predicate would make the badge a fake door.
 */
public final class CaseOverdueFilter {

    /** Sys-config key holding the overdue threshold in hours. */
    public static final String CONFIG_KEY_TIMEOUT_HOURS = "review.timeout-hours";

    /** Conservative default when the key is missing, blank or not a number. */
    public static final int DEFAULT_TIMEOUT_HOURS = 72;

    private CaseOverdueFilter() {
    }

    /**
     * Predicate selecting review-state cases assigned at or before the cutoff.
     *
     * @param alias table alias prefix ("tc" for aliased queries, "" for none);
     *              one placeholder argument (the threshold in hours) is produced.
     */
    public static String overdueClause(String alias) {
        String p = alias == null || alias.isEmpty() ? "" : alias + ".";
        return p + "status IN (1, 2) AND " + p + "assigned_at IS NOT NULL AND " + p
                + "assigned_at <= now() - (? || ' hours')::interval";
    }

    /** Resolves the threshold; falls back to the default on missing or malformed values. */
    public static int resolveHours(ConfigService configService) {
        try {
            return Integer.parseInt(
                    configService.getValue(CONFIG_KEY_TIMEOUT_HOURS, String.valueOf(DEFAULT_TIMEOUT_HOURS)).trim());
        } catch (NumberFormatException e) {
            return DEFAULT_TIMEOUT_HOURS;
        }
    }

    /**
     * Extends a built case WHERE fragment with the overdue predicate when the
     * door is armed. A disabled threshold (value <= 0) yields an honest empty
     * page: the badge would show zero, so the list must not widen.
     */
    public static CaseFilteredWhere apply(CaseFilteredWhere where, boolean enabled, ConfigService configService) {
        if (!enabled) {
            return where;
        }
        int hours = resolveHours(configService);
        if (hours <= 0) {
            return new CaseFilteredWhere(where.sql() + " AND 1=0", where.args());
        }
        List<Object> args = new ArrayList<>(where.args());
        args.add(String.valueOf(hours));
        return new CaseFilteredWhere(where.sql() + " AND " + overdueClause(""), args);
    }
}
