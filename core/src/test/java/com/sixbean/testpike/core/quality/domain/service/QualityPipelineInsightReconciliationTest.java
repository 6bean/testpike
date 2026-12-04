package com.sixbean.testpike.core.quality.domain.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.cost.api.dto.CostDimItem;
import com.sixbean.testpike.core.cost.api.dto.CostOverviewView;
import com.sixbean.testpike.core.cost.domain.service.CostService;
import com.sixbean.testpike.core.judge.api.dto.CalibrationGroupView;
import com.sixbean.testpike.core.judge.domain.service.JudgeCalibrationProfileService;
import com.sixbean.testpike.core.quality.api.dto.QualityAlertRow;
import com.sixbean.testpike.core.quality.api.dto.QualityAlertState;
import com.sixbean.testpike.core.quality.api.dto.QualityInsightView;
import com.sixbean.testpike.core.quality.api.dto.QualityTrendPoint;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Reconciliation contract of the trend and alert read against the ledgers it
 * restates, run on the real slot database without mocks.
 *
 * <p>What is pinned here: the month window stays clamped and always ends at the
 * current month; every series number equals the same figure computed straight
 * from its own ledger; the fidelity alert follows the existing retention-floor
 * config key; the judge alert follows the qualification flags the calibration
 * profile already publishes; a scope without rows answers thin buckets instead
 * of failing; and the read leaves every ledger untouched.
 */
@SpringBootTest(classes = CoreApplication.class)
class QualityPipelineInsightReconciliationTest {

    private static final long ABSENT_PROJECT_ID = 9_999_999_999L;
    private static final String KEY_FIDELITY_RETENTION_FLOOR = "ai.doc.fidelity-retention-floor";

    @Autowired
    private QualityPipelineService pipeline;

    @Autowired
    private NamedParameterJdbcTemplate named;

    @Autowired
    private JudgeCalibrationProfileService judgeProfiles;

    @Autowired
    private CostService costService;

    @Autowired
    private ConfigService configService;

    @Test
    void clampsTheWindowAndEndsItAtTheCurrentMonth() {
        QualityInsightView narrow = pipeline.insight(null, 0);
        assertTrue(narrow.months() >= 1, "window must clamp up to at least one month");
        QualityInsightView wide = pipeline.insight(null, 99);
        assertEquals(24, wide.months(), "window must clamp down to the bounded cap");
        assertEquals(YearMonth.now().toString(), wide.toMonth());
        Set<String> window = monthLabels(wide.months());
        for (QualityTrendPoint point : wide.trend()) {
            assertTrue(window.contains(point.month()),
                    "bucket " + point.month() + " outside the answered window");
        }
    }

    @Test
    void fidelityBucketsRestateTheLedgerDirectly() {
        QualityInsightView view = pipeline.insight(null, 6);
        Map<String, long[]> direct = new HashMap<>();
        for (Map<String, Object> row : named.queryForList(
                "SELECT to_char(date_trunc('month', created_at), 'YYYY-MM') AS bucket,"
                        + " COALESCE(SUM(injected_tokens), 0) AS injected,"
                        + " COALESCE(SUM(source_tokens), 0) AS source"
                        + " FROM tp_doc_extract_fidelity GROUP BY 1",
                new MapSqlParameterSource())) {
            direct.put((String) row.get("bucket"), new long[] {
                    ((Number) row.get("injected")).longValue(),
                    ((Number) row.get("source")).longValue()});
        }
        List<QualityTrendPoint> points = seriesFor(view, "doc_fidelity");
        assertEquals(6, points.size());
        for (QualityTrendPoint point : points) {
            long[] pair = direct.getOrDefault(point.month(), new long[] {0L, 0L});
            assertEquals(pair[1], point.denominator(), "denominator of " + point.month());
            assertEquals(pair[0], point.numerator(), "numerator of " + point.month());
            double expected = pair[1] > 0 ? Math.round(pair[0] * 10000.0d / pair[1]) / 100.0d : 0.0d;
            double actual = point.value() == null ? 0.0d : point.value();
            assertTrue(Math.abs(expected - actual) < 0.011, "value drift in " + point.month());
        }
    }

    @Test
    void costAndLatencyBucketsMatchTheirOwnReads() {
        QualityInsightView view = pipeline.insight(null, 3);
        for (QualityTrendPoint point : seriesFor(view, "llm_cost_amount")) {
            CostOverviewView overview = costService.overview(point.month(), null);
            CostDimItem total = overview == null ? null : overview.total();
            double expected = total == null || total.amount() == null ? 0.0d : total.amount().doubleValue();
            double actual = point.value() == null ? 0.0d : point.value();
            assertTrue(Math.abs(expected - actual) < 0.011, "cost drift in " + point.month());
        }
        Map<String, double[]> direct = new HashMap<>();
        YearMonth to = YearMonth.now();
        for (Map<String, Object> row : named.queryForList(
                "SELECT to_char(date_trunc('month', created_at), 'YYYY-MM') AS bucket,"
                        + " COUNT(*) AS sample_rows, AVG(latency_ms) AS avg_ms,"
                        + " PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95_ms"
                        + " FROM tp_llm_usage_sample"
                        + " WHERE created_at >= :from AND created_at < :to AND latency_ms IS NOT NULL"
                        + " GROUP BY 1",
                new MapSqlParameterSource()
                        .addValue("from", to.minusMonths(2).atDay(1).atStartOfDay())
                        .addValue("to", to.atEndOfMonth().plusDays(1).atStartOfDay()))) {
            direct.put((String) row.get("bucket"), new double[] {
                    ((Number) row.get("avg_ms")).doubleValue(),
                    ((Number) row.get("p95_ms")).doubleValue()});
        }
        for (QualityTrendPoint point : seriesFor(view, "llm_latency_avg")) {
            assertCloseToLedger(point, direct.get(point.month()), 0);
        }
        for (QualityTrendPoint point : seriesFor(view, "llm_latency_p95")) {
            assertCloseToLedger(point, direct.get(point.month()), 1);
        }
    }

    @Test
    void fidelityAlertFollowsTheExistingFloorKey() {
        QualityInsightView view = pipeline.insight(null, 3);
        QualityAlertRow alert = alertFor(view, "doc_fidelity");
        assertNotNull(alert);
        assertEquals(KEY_FIDELITY_RETENTION_FLOOR, alert.floorKey());
        double floor = Double.parseDouble(
                configService.getValue(KEY_FIDELITY_RETENTION_FLOOR, "0.95")) * 100.0d;
        assertTrue(Math.abs(floor - alert.floorValue()) < 0.011, "floor drift vs the config key");
        if (alert.actual() == null) {
            assertEquals(QualityAlertState.NO_DATA, alert.state());
        } else if (alert.actual() < floor) {
            assertEquals(QualityAlertState.BREACH, alert.state());
        } else {
            assertEquals(QualityAlertState.OK, alert.state());
        }
    }

    @Test
    void judgeAlertRestatesTheCalibrationProfile() {
        QualityInsightView view = pipeline.insight(null, 3);
        QualityAlertRow alert = alertFor(view, "judge_agreement");
        assertNotNull(alert);
        List<CalibrationGroupView> groups = judgeProfiles.profile(null, null, null);
        if (groups.isEmpty()) {
            assertEquals(QualityAlertState.NO_DATA, alert.state());
            return;
        }
        boolean breach = groups.stream().anyMatch(group -> !group.qualified());
        assertEquals(breach ? QualityAlertState.BREACH : QualityAlertState.OK, alert.state());
        double meanKappa = groups.stream().mapToDouble(CalibrationGroupView::kappaPass).average()
                .orElse(0.0d) * 100.0d;
        assertNotNull(alert.actual());
        assertTrue(Math.abs(Math.round(meanKappa * 100.0d) / 100.0d - alert.actual()) < 0.011,
                "judge mean drifted from the published profile");
    }

    @Test
    void absentProjectAnswersThinBucketsWithoutFailing() {
        QualityInsightView view = pipeline.insight(ABSENT_PROJECT_ID, 2);
        for (QualityTrendPoint point : view.trend()) {
            if ("doc_fidelity".equals(point.metric()) || "dialog_grounding_injection".equals(point.metric())) {
                assertEquals(0L, point.denominator(), "absent scope must answer zero rows");
            } else {
                assertEquals(0L, point.sampleSize(), "absent scope must answer zero samples");
            }
        }
    }

    @Test
    void insightReadLeavesEveryLedgerUntouched() {
        MapSqlParameterSource empty = new MapSqlParameterSource();
        long fidelityBefore = countRows("SELECT COUNT(*) FROM tp_doc_extract_fidelity", empty);
        long messageBefore = countRows("SELECT COUNT(*) FROM tp_ai_chat_message", empty);
        long sampleBefore = countRows("SELECT COUNT(*) FROM tp_llm_usage_sample", empty);
        pipeline.insight(null, 12);
        pipeline.insight(null, 12);
        assertEquals(fidelityBefore, countRows("SELECT COUNT(*) FROM tp_doc_extract_fidelity", empty));
        assertEquals(messageBefore, countRows("SELECT COUNT(*) FROM tp_ai_chat_message", empty));
        assertEquals(sampleBefore, countRows("SELECT COUNT(*) FROM tp_llm_usage_sample", empty));
    }

    private static Set<String> monthLabels(int months) {
        Set<String> labels = new HashSet<>();
        YearMonth to = YearMonth.now();
        for (int back = months - 1; back >= 0; back--) {
            labels.add(to.minusMonths(back).toString());
        }
        return labels;
    }

    private static List<QualityTrendPoint> seriesFor(QualityInsightView view, String metric) {
        List<QualityTrendPoint> points = new ArrayList<>();
        for (QualityTrendPoint point : view.trend()) {
            if (metric.equals(point.metric())) {
                points.add(point);
            }
        }
        assertTrue(points.size() > 0, "series missing for " + metric);
        return points;
    }

    private static QualityAlertRow alertFor(QualityInsightView view, String metric) {
        return view.alerts().stream().filter(a -> metric.equals(a.metric())).findFirst().orElse(null);
    }

    private static void assertCloseToLedger(QualityTrendPoint point, double[] ledger, int slot) {
        if (ledger == null) {
            assertTrue(point.value() == null || Math.abs(point.value()) < 0.011,
                    "month without rows must stay empty: " + point.month());
            assertEquals(0L, point.sampleSize());
            return;
        }
        assertNotNull(point.value());
        assertTrue(Math.abs(ledger[slot] - point.value()) < 0.011,
                "latency drift in " + point.month());
    }

    private long countRows(String sql, MapSqlParameterSource params) {
        return ((Number) named.queryForObject(sql, params, Long.class)).longValue();
    }
}
