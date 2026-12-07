package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.core.config.domain.service.ConfigService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Overdue door predicate single source. The dashboard "overdue" badge and the
 * review list armed with overdueOnly must read exactly one clause and one
 * config key, otherwise clicking the badge lands on a different row set than
 * the number it shows. This suite pins the clause shape and the config
 * resolution without touching the database; the row-level behaviour is covered
 * by the service test alongside it.
 */
class CaseOverdueFilterTest {

    /** Fixed-answer config source: one key, one value, everything else default. */
    private static final class StubConfigService implements ConfigService {
        private final String timeoutHours;

        StubConfigService(String timeoutHours) {
            this.timeoutHours = timeoutHours;
        }

        @Override
        public com.sixbean.testpike.core.config.api.dto.ConfigInfo create(Long operatorId,
                com.sixbean.testpike.core.config.api.dto.ConfigInput input) {
            throw new UnsupportedOperationException("read path only");
        }

        @Override
        public com.sixbean.testpike.core.config.api.dto.ConfigInfo update(Long operatorId, long id,
                com.sixbean.testpike.core.config.api.dto.ConfigInput input) {
            throw new UnsupportedOperationException("read path only");
        }

        @Override
        public void delete(Long operatorId, long id) {
            throw new UnsupportedOperationException("read path only");
        }

        @Override
        public List<com.sixbean.testpike.core.config.api.dto.ConfigInfo> list(String groupName) {
            return List.of();
        }

        @Override
        public String getValue(String configKey, String defaultValue) {
            if (CaseOverdueFilter.CONFIG_KEY_TIMEOUT_HOURS.equals(configKey)) {
                return timeoutHours == null ? defaultValue : timeoutHours;
            }
            return defaultValue;
        }
    }

    private static CaseFilteredWhere plainWhere() {
        return new CaseFilteredWhere(" WHERE deleted = 0", List.of());
    }

    @Test
    void clauseMatchesTheDashboardOverdueRule() {
        String clause = CaseOverdueFilter.overdueClause("tc");
        assertTrue(clause.contains("tc.assigned_at IS NOT NULL"),
                "rows without an assignment timestamp must be excluded: " + clause);
        assertTrue(clause.contains("now() - (? || ' hours')::interval"),
                "threshold must come from the same interval cast as the badge count: " + clause);
        assertTrue(clause.contains("tc.status IN (1, 2)"),
                "the door must cover exactly the review states the badge counts: " + clause);
        assertEquals("status IN (1, 2) AND assigned_at IS NOT NULL"
                        + " AND assigned_at <= now() - (? || ' hours')::interval",
                CaseOverdueFilter.overdueClause(""));
    }

    @Test
    void configKeyIsTheReviewTimeoutKey() {
        assertEquals("review.timeout-hours", CaseOverdueFilter.CONFIG_KEY_TIMEOUT_HOURS);
        assertEquals(72, CaseOverdueFilter.DEFAULT_TIMEOUT_HOURS);
    }

    @Test
    void resolveHoursFallsBackOnBlankAndGarbage() {
        assertEquals(12, CaseOverdueFilter.resolveHours(new StubConfigService("12")));
        assertEquals(CaseOverdueFilter.DEFAULT_TIMEOUT_HOURS,
                CaseOverdueFilter.resolveHours(new StubConfigService("  ")));
        assertEquals(CaseOverdueFilter.DEFAULT_TIMEOUT_HOURS,
                CaseOverdueFilter.resolveHours(new StubConfigService("abc")));
        assertEquals(CaseOverdueFilter.DEFAULT_TIMEOUT_HOURS,
                CaseOverdueFilter.resolveHours(new StubConfigService(null)));
        assertEquals(0, CaseOverdueFilter.resolveHours(new StubConfigService("0")));
    }

    @Test
    void disabledFilterKeepsTheWhereUntouched() {
        CaseFilteredWhere where = plainWhere();
        CaseFilteredWhere applied = CaseOverdueFilter.apply(where, false, new StubConfigService("12"));
        assertEquals(where.sql(), applied.sql());
        assertEquals(where.args(), applied.args());
    }

    @Test
    void enabledFilterAppendsClauseAndThresholdArgument() {
        CaseFilteredWhere applied = CaseOverdueFilter.apply(plainWhere(), true, new StubConfigService("12"));
        assertTrue(applied.sql().contains(CaseOverdueFilter.overdueClause("")), applied.sql());
        assertEquals(List.of("12"), applied.args());
    }

    @Test
    void zeroHourThresholdIsAnHonestEmptyPage() {
        // The badge shows 0 when the threshold is disabled; the armed list must
        // not silently fall back to "all rows" (that would be a fake door).
        CaseFilteredWhere applied = CaseOverdueFilter.apply(plainWhere(), true, new StubConfigService("0"));
        assertTrue(applied.sql().contains("1=0"), applied.sql());
        assertFalse(applied.sql().contains("tc.assigned_at"),
                "no placeholder clause may survive when the threshold is off: " + applied.sql());
        assertTrue(applied.args().isEmpty());
    }
}
