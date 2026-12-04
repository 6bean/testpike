package com.sixbean.testpike.core.quality.domain.service.impl;

import com.sixbean.testpike.core.behavior.api.dto.GoldenDriftPageView;
import com.sixbean.testpike.core.behavior.api.dto.GoldenDriftVerdict;
import com.sixbean.testpike.core.behavior.domain.component.GoldenDriftGate;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.cost.api.dto.CostDimItem;
import com.sixbean.testpike.core.cost.api.dto.CostOverviewView;
import com.sixbean.testpike.core.cost.domain.service.CostService;
import com.sixbean.testpike.core.judge.api.dto.CalibrationGroupView;
import com.sixbean.testpike.core.judge.domain.service.JudgeCalibrationProfileService;
import com.sixbean.testpike.core.quality.api.dto.QualityAccountRow;
import com.sixbean.testpike.core.quality.api.dto.QualityAccountState;
import com.sixbean.testpike.core.quality.api.dto.QualityAlertRow;
import com.sixbean.testpike.core.quality.api.dto.QualityAlertState;
import com.sixbean.testpike.core.quality.api.dto.QualityInsightView;
import com.sixbean.testpike.core.quality.api.dto.QualityPipelineView;
import com.sixbean.testpike.core.quality.api.dto.QualityTrendPoint;
import com.sixbean.testpike.core.quality.domain.service.QualityPipelineService;
import com.sixbean.testpike.core.tags.api.dto.ComplianceFrameworkCoverage;
import com.sixbean.testpike.core.tags.domain.service.ComplianceFrameworkCoverageService;
import com.sixbean.testpike.common.exception.ServiceException;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Aggregates the existing quality ledgers with plain reads only.
 *
 * <p>Each account points at the row set its number came from. Rate accounts
 * travel with their numerator and denominator so a thin sample stays visible;
 * the judge and golden accounts call the services that already score those
 * stages rather than re-deriving anything here; the mutation-scoring account is
 * reported as awaiting its producing feature until that ledger exists.
 */
@Service
public class QualityPipelineServiceImpl implements QualityPipelineService {

    /** Machine keys of the accounts, in the order the dashboard lists them. */
    public static final String METRIC_FIDELITY = "doc_fidelity";
    public static final String METRIC_ANCHOR_COVERAGE = "element_anchor_coverage";
    public static final String METRIC_GROUNDING_INJECTION = "dialog_grounding_injection";
    public static final String METRIC_JUDGE_AGREEMENT = "judge_agreement";
    public static final String METRIC_GOLDEN_PASS_RATE = "golden_route_pass_rate";
    public static final String METRIC_SELECTION_PASS_RATE = "intent_selection_pass_rate";
    public static final String METRIC_MUTATION_KILL_RATE = "mutation_kill_rate";
    public static final String METRIC_COST_AMOUNT = "llm_cost_amount";
    public static final String METRIC_CALL_COUNT = "llm_call_count";
    public static final String METRIC_LATENCY_AVG = "llm_latency_avg";
    public static final String METRIC_LATENCY_P95 = "llm_latency_p95";
    public static final String METRIC_COMPLIANCE_TAG_COVERAGE = "compliance_tag_coverage";

    /**
     * Stable ledger keys shown in the source line. The dashboard renders each
     * key through the locale map (quality.sources.*), so physical table names
     * never reach the screen; the key-to-table mapping stays here for audit.
     */
    public static final String SOURCE_DOC_FIDELITY = "doc_fidelity"; // tp_doc_extract_fidelity
    public static final String SOURCE_WEB_ELEMENT = "web_element"; // tp_web_element
    public static final String SOURCE_CHAT_GROUNDING = "chat_grounding"; // tp_ai_chat_frame over tp_ai_chat_message
    public static final String SOURCE_JUDGE_CALIBRATION = "judge_calibration"; // JudgeCalibrationProfile read
    public static final String SOURCE_GOLDEN_ROUTE = "golden_route"; // tp_ai_golden_drift_verdict
    public static final String SOURCE_GOLDEN_SELECTION = "golden_selection"; // tp_ai_golden_drift_verdict
    public static final String SOURCE_LLM_USAGE = "llm_usage"; // tp_llm_usage_sample (cost + latency reads)
    public static final String SOURCE_MUTATION_SCORING = "mutation_scoring"; // assertion-perturb scoring ledger
    public static final String SOURCE_TAG_LINKAGE = "tag_linkage"; // tp_case_tag over the compliance namespace of tp_tag_dict

    /** Newest route replays read for the golden account (bounded, never a full scan). */
    private static final int GOLDEN_WINDOW = 50;

    /** Month-window bounds of the trend read (bounded, never a full history scan). */
    private static final int TREND_MIN_MONTHS = 1;
    private static final int TREND_MAX_MONTHS = 24;

    /** Existing config floor that judges extraction fidelity; read only, never written here. */
    private static final String KEY_FIDELITY_RETENTION_FLOOR = "ai.doc.fidelity-retention-floor";
    private static final String SHIPPED_RETENTION_FLOOR = "0.95";

    private final NamedParameterJdbcTemplate named;
    private final JudgeCalibrationProfileService judgeProfiles;
    private final GoldenDriftGate goldenDriftGate;
    private final CostService costService;
    private final ConfigService configService;
    private final ComplianceFrameworkCoverageService complianceCoverage;

    public QualityPipelineServiceImpl(NamedParameterJdbcTemplate named,
                                      JudgeCalibrationProfileService judgeProfiles,
                                      GoldenDriftGate goldenDriftGate,
                                      CostService costService,
                                      ConfigService configService,
                                      ComplianceFrameworkCoverageService complianceCoverage) {
        this.named = named;
        this.judgeProfiles = judgeProfiles;
        this.goldenDriftGate = goldenDriftGate;
        this.costService = costService;
        this.configService = configService;
        this.complianceCoverage = complianceCoverage;
    }

    @Override
    public QualityPipelineView aggregate(Long projectId, String month) {
        String billingMonth = resolveMonth(month);
        List<QualityAccountRow> rows = new ArrayList<>();
        rows.add(fidelityAccount(projectId));
        rows.add(anchorCoverageAccount(projectId));
        rows.add(groundingAccount(projectId));
        rows.add(judgeAccount());
        rows.add(goldenAccount());
        rows.add(selectionAccount());
        rows.add(complianceTagAccount(projectId));
        rows.add(QualityAccountRow.awaiting(METRIC_MUTATION_KILL_RATE, SOURCE_MUTATION_SCORING));
        rows.addAll(costAccounts(billingMonth, projectId));
        rows.addAll(latencyAccounts(billingMonth, projectId));
        return new QualityPipelineView(projectId, billingMonth, List.copyOf(rows));
    }

    /**
     * Token fidelity of document extraction: injected tokens over the source
     * tokens the run should have read, weighted by volume rather than averaged
     * per run so one short document cannot lift the whole platform number.
     */
    private QualityAccountRow fidelityAccount(Long projectId) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) AS sample_rows,")
                .append(" COALESCE(SUM(f.injected_tokens), 0) AS injected,")
                .append(" COALESCE(SUM(f.source_tokens), 0) AS source")
                .append(" FROM tp_doc_extract_fidelity f");
        if (projectId != null) {
            // Rows live on two planes: a document anchor, or a question-generation
            // job anchor whose temporary document may already be reclaimed. Both
            // planes reach the owning project; an unanchored row belongs to none.
            sql.append(" LEFT JOIN tp_document doc ON doc.id = f.ref_document_id")
                    .append(" LEFT JOIN tp_qa_gen_job job ON job.id = f.ref_qa_job_id")
                    .append(" LEFT JOIN tp_document jobdoc ON jobdoc.id = job.document_id")
                    .append(" WHERE COALESCE(doc.project_id, jobdoc.project_id) = :projectId");
            params.addValue("projectId", projectId);
        }
        Map<String, Object> row = named.queryForMap(sql.toString(), params);
        long sample = asLong(row.get("sample_rows"));
        if (sample == 0L) {
            return QualityAccountRow.rate(METRIC_FIDELITY, 0L, 0L, SOURCE_DOC_FIDELITY);
        }
        return QualityAccountRow.rate(METRIC_FIDELITY,
                asLong(row.get("injected")), asLong(row.get("source")), SOURCE_DOC_FIDELITY);
    }

    /**
     * Share of live page elements that carry at least one locator anchor.
     * Retired rows are excluded: they wait for the retention sweep and would
     * pull the rate down for a reason the reader cannot act on.
     */
    private QualityAccountRow anchorCoverageAccount(Long projectId) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) AS total_elements,")
                .append(" COUNT(*) FILTER (WHERE jsonb_array_length(anchors) > 0) AS anchored")
                .append(" FROM tp_web_element WHERE state <> 3");
        if (projectId != null) {
            sql.append(" AND project_id = :projectId");
            params.addValue("projectId", projectId);
        }
        Map<String, Object> row = named.queryForMap(sql.toString(), params);
        return QualityAccountRow.rate(METRIC_ANCHOR_COVERAGE,
                asLong(row.get("anchored")), asLong(row.get("total_elements")), SOURCE_WEB_ELEMENT);
    }

    /**
     * Share of dialog answers that were built on injected grounding material.
     * The cite frame is what the run emitted per grounded source, so a turn
     * without one is an answer the model produced from its own words.
     */
    private QualityAccountRow groundingAccount(Long projectId) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) AS answer_turns,")
                .append(" COUNT(*) FILTER (WHERE EXISTS (SELECT 1 FROM tp_ai_chat_frame f")
                .append("   WHERE f.message_id = m.id AND f.event_type = 'cite')) AS grounded_turns")
                .append(" FROM tp_ai_chat_message m");
        if (projectId != null) {
            sql.append(" JOIN tp_ai_chat_session s ON s.id = m.session_id");
            params.addValue("projectId", projectId);
        }
        // Only answer turns count: a question carries no grounding of its own
        // and would otherwise halve the rate for every conversation.
        sql.append(" WHERE m.role = 'assistant'");
        if (projectId != null) {
            sql.append(" AND s.project_id = :projectId");
        }
        Map<String, Object> row = named.queryForMap(sql.toString(), params);
        return QualityAccountRow.rate(METRIC_GROUNDING_INJECTION,
                asLong(row.get("grounded_turns")), asLong(row.get("answer_turns")),
                SOURCE_CHAT_GROUNDING);
    }

    /**
     * Judge agreement over the calibration profile the judge stage already
     * publishes. The mean of the published per-group kappa is shown; the
     * qualification threshold stays where it is decided, this read only averages.
     */
    private QualityAccountRow judgeAccount() {
        List<CalibrationGroupView> groups = judgeProfiles.profile(null, null, null);
        if (groups.isEmpty()) {
            return QualityAccountRow.mean(METRIC_JUDGE_AGREEMENT, null, 0L, SOURCE_JUDGE_CALIBRATION);
        }
        double meanKappa = groups.stream().mapToDouble(CalibrationGroupView::kappaPass).average()
                .orElse(0.0d);
        return QualityAccountRow.mean(METRIC_JUDGE_AGREEMENT, meanKappa * 100.0d, groups.size(),
                SOURCE_JUDGE_CALIBRATION);
    }

    /**
     * Pass rate of the newest golden replay rows on the route axis, read through
     * the ledger page the replay gate itself uses (bounded window, total travels
     * with the page so the reader sees when the window is only part of the ledger).
     */
    private QualityAccountRow goldenAccount() {
        GoldenDriftPageView page = goldenDriftGate.routeVerdictsPage(null, null, null, 1, GOLDEN_WINDOW);
        long passed = page.rows().stream().filter(GoldenDriftVerdict::passed).count();
        return QualityAccountRow.rate(METRIC_GOLDEN_PASS_RATE, passed, page.rows().size(),
                SOURCE_GOLDEN_ROUTE);
    }

    /**
     * Pass rate of the newest intent-selection replays. Same ledger, same
     * bounded window, different axis: the two routes are compared over the
     * selection golden pack, so a catalog or prompt change that makes the
     * model pick the wrong tool shows up here without touching the route tile.
     */
    private QualityAccountRow selectionAccount() {
        GoldenDriftPageView page = goldenDriftGate.selectionVerdictsPage(null, null, null, 1, GOLDEN_WINDOW);
        long passed = page.rows().stream().filter(GoldenDriftVerdict::passed).count();
        return QualityAccountRow.rate(METRIC_SELECTION_PASS_RATE, passed, page.rows().size(),
                SOURCE_GOLDEN_SELECTION);
    }

    /**
     * Share of live test cases carrying at least one compliance framework tag.
     * The number comes from the tag domain coverage column, so the dashboard and
     * the report center quote one definition; cases without a tag stay in the
     * denominator and are never folded into a framework entry.
     */
    private QualityAccountRow complianceTagAccount(Long projectId) {
        ComplianceFrameworkCoverage coverage = complianceCoverage.coverage(projectId);
        long tagged = coverage.taggedCases();
        return QualityAccountRow.rate(METRIC_COMPLIANCE_TAG_COVERAGE, tagged,
                tagged + coverage.untaggedCases(), SOURCE_TAG_LINKAGE);
    }

    /** Money spent and calls made in one billing month, straight from the cost read. */
    private List<QualityAccountRow> costAccounts(String month, Long projectId) {
        CostOverviewView overview = costService.overview(month, projectId);
        CostDimItem total = overview == null ? null : overview.total();
        double amount = total == null || total.amount() == null ? 0.0d : total.amount().doubleValue();
        long calls = total == null ? 0L : total.calls();
        String source = SOURCE_LLM_USAGE;
        return List.of(
                QualityAccountRow.amount(METRIC_COST_AMOUNT, amount,
                        QualityAccountRow.UNIT_CURRENCY, calls, source),
                QualityAccountRow.amount(METRIC_CALL_COUNT, calls,
                        QualityAccountRow.UNIT_COUNT, calls, source));
    }

    /**
     * Request latency of the LLM calls booked in one billing month, read straight
     * from the usage sample ledger: the average plus the 95th percentile, so a
     * reader sees both the typical call and the slow tail. Rows that never
     * recorded a latency are excluded instead of being counted as instant.
     */
    private List<QualityAccountRow> latencyAccounts(String month, Long projectId) {
        YearMonth ym = YearMonth.parse(month);
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", ym.atDay(1).atStartOfDay())
                .addValue("to", ym.atEndOfMonth().plusDays(1).atStartOfDay());
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) AS sample_rows,")
                .append(" AVG(latency_ms) AS avg_ms,")
                .append(" PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95_ms")
                .append(" FROM tp_llm_usage_sample")
                .append(" WHERE created_at >= :from AND created_at < :to")
                .append(" AND latency_ms IS NOT NULL");
        if (projectId != null) {
            sql.append(" AND project_id = :projectId");
            params.addValue("projectId", projectId);
        }
        Map<String, Object> row = named.queryForMap(sql.toString(), params);
        long sample = asLong(row.get("sample_rows"));
        String source = SOURCE_LLM_USAGE;
        if (sample == 0L) {
            return List.of(
                    new QualityAccountRow(METRIC_LATENCY_AVG, null, null, null, 0L,
                            QualityAccountRow.UNIT_MILLIS, QualityAccountState.NO_DATA, source),
                    new QualityAccountRow(METRIC_LATENCY_P95, null, null, null, 0L,
                            QualityAccountRow.UNIT_MILLIS, QualityAccountState.NO_DATA, source));
        }
        return List.of(
                QualityAccountRow.amount(METRIC_LATENCY_AVG, asDouble(row.get("avg_ms")),
                        QualityAccountRow.UNIT_MILLIS, sample, source),
                QualityAccountRow.amount(METRIC_LATENCY_P95, asDouble(row.get("p95_ms")),
                        QualityAccountRow.UNIT_MILLIS, sample, source));
    }


    @Override
    public QualityInsightView insight(Long projectId, int months) {
        int window = Math.clamp(months, TREND_MIN_MONTHS, TREND_MAX_MONTHS);
        YearMonth to = YearMonth.now();
        List<YearMonth> buckets = new ArrayList<>();
        for (int back = window - 1; back >= 0; back--) {
            buckets.add(to.minusMonths(back));
        }
        List<QualityTrendPoint> trend = new ArrayList<>();
        trend.addAll(fidelitySeries(projectId, buckets));
        trend.addAll(groundingSeries(projectId, buckets));
        trend.addAll(costSeries(projectId, buckets));
        trend.addAll(latencySeries(projectId, buckets));
        List<QualityAlertRow> alerts = List.of(fidelityAlert(trend), judgeAlert());
        return new QualityInsightView(window, to.toString(), List.copyOf(trend), alerts);
    }

    /**
     * Monthly token fidelity buckets straight from the fidelity ledger's own
     * time column; the same weighted arithmetic as the snapshot account.
     */
    private List<QualityTrendPoint> fidelitySeries(Long projectId, List<YearMonth> buckets) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder(
                "SELECT to_char(date_trunc('month', f.created_at), 'YYYY-MM') AS bucket,")
                .append(" COALESCE(SUM(f.injected_tokens), 0) AS injected,")
                .append(" COALESCE(SUM(f.source_tokens), 0) AS source")
                .append(" FROM tp_doc_extract_fidelity f");
        if (projectId != null) {
            sql.append(" LEFT JOIN tp_document doc ON doc.id = f.ref_document_id")
                    .append(" LEFT JOIN tp_qa_gen_job job ON job.id = f.ref_qa_job_id")
                    .append(" LEFT JOIN tp_document jobdoc ON jobdoc.id = job.document_id")
                    .append(" WHERE COALESCE(doc.project_id, jobdoc.project_id) = :projectId");
            params.addValue("projectId", projectId);
        }
        sql.append(" GROUP BY 1");
        Map<String, long[]> byBucket = new HashMap<>();
        for (Map<String, Object> row : named.queryForList(sql.toString(), params)) {
            byBucket.put((String) row.get("bucket"),
                    new long[] {asLong(row.get("injected")), asLong(row.get("source"))});
        }
        List<QualityTrendPoint> points = new ArrayList<>();
        for (YearMonth bucket : buckets) {
            long[] pair = byBucket.get(bucket.toString());
            points.add(QualityTrendPoint.rate(bucket.toString(), METRIC_FIDELITY,
                    pair == null ? 0L : pair[0], pair == null ? 0L : pair[1]));
        }
        return points;
    }

    /** Monthly grounding share over the answer turns booked in each month. */
    private List<QualityTrendPoint> groundingSeries(Long projectId, List<YearMonth> buckets) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder sql = new StringBuilder(
                "SELECT to_char(date_trunc('month', m.created_at), 'YYYY-MM') AS bucket,")
                .append(" COUNT(*) AS answer_turns,")
                .append(" COUNT(*) FILTER (WHERE EXISTS (SELECT 1 FROM tp_ai_chat_frame f")
                .append("   WHERE f.message_id = m.id AND f.event_type = 'cite')) AS grounded_turns")
                .append(" FROM tp_ai_chat_message m");
        if (projectId != null) {
            sql.append(" JOIN tp_ai_chat_session s ON s.id = m.session_id");
            params.addValue("projectId", projectId);
        }
        // Only answer turns count: a question carries no grounding of its own
        // and would otherwise halve the rate for every conversation.
        sql.append(" WHERE m.role = 'assistant'");
        if (projectId != null) {
            sql.append(" AND s.project_id = :projectId");
        }
        sql.append(" GROUP BY 1");
        Map<String, long[]> byBucket = new HashMap<>();
        for (Map<String, Object> row : named.queryForList(sql.toString(), params)) {
            byBucket.put((String) row.get("bucket"),
                    new long[] {asLong(row.get("grounded_turns")), asLong(row.get("answer_turns"))});
        }
        List<QualityTrendPoint> points = new ArrayList<>();
        for (YearMonth bucket : buckets) {
            long[] pair = byBucket.get(bucket.toString());
            points.add(QualityTrendPoint.rate(bucket.toString(), METRIC_GROUNDING_INJECTION,
                    pair == null ? 0L : pair[0], pair == null ? 0L : pair[1]));
        }
        return points;
    }

    /** Money and calls per month, answered by the cost read the snapshot uses. */
    private List<QualityTrendPoint> costSeries(Long projectId, List<YearMonth> buckets) {
        List<QualityTrendPoint> points = new ArrayList<>();
        for (YearMonth bucket : buckets) {
            CostOverviewView overview = costService.overview(bucket.toString(), projectId);
            CostDimItem total = overview == null ? null : overview.total();
            double amount = total == null || total.amount() == null ? 0.0d : total.amount().doubleValue();
            long calls = total == null ? 0L : total.calls();
            points.add(QualityTrendPoint.amount(bucket.toString(), METRIC_COST_AMOUNT,
                    amount, calls, QualityAccountRow.UNIT_CURRENCY));
            points.add(QualityTrendPoint.amount(bucket.toString(), METRIC_CALL_COUNT,
                    calls, calls, QualityAccountRow.UNIT_COUNT));
        }
        return points;
    }

    /** Average and p95 latency of each month, from the usage sample ledger. */
    private List<QualityTrendPoint> latencySeries(Long projectId, List<YearMonth> buckets) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("from", buckets.get(0).atDay(1).atStartOfDay())
                .addValue("to", buckets.get(buckets.size() - 1).atEndOfMonth().plusDays(1).atStartOfDay());
        StringBuilder sql = new StringBuilder(
                "SELECT to_char(date_trunc('month', created_at), 'YYYY-MM') AS bucket,")
                .append(" COUNT(*) AS sample_rows, AVG(latency_ms) AS avg_ms,")
                .append(" PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95_ms")
                .append(" FROM tp_llm_usage_sample")
                .append(" WHERE created_at >= :from AND created_at < :to")
                .append(" AND latency_ms IS NOT NULL");
        if (projectId != null) {
            sql.append(" AND project_id = :projectId");
            params.addValue("projectId", projectId);
        }
        sql.append(" GROUP BY 1");
        Map<String, double[]> byBucket = new HashMap<>();
        Map<String, Long> sampleByBucket = new HashMap<>();
        for (Map<String, Object> row : named.queryForList(sql.toString(), params)) {
            String bucket = (String) row.get("bucket");
            byBucket.put(bucket, new double[] {asDouble(row.get("avg_ms")), asDouble(row.get("p95_ms"))});
            sampleByBucket.put(bucket, asLong(row.get("sample_rows")));
        }
        List<QualityTrendPoint> points = new ArrayList<>();
        for (YearMonth bucket : buckets) {
            String label = bucket.toString();
            double[] pair = byBucket.get(label);
            long sample = sampleByBucket.getOrDefault(label, 0L);
            points.add(pair == null
                    ? new QualityTrendPoint(label, METRIC_LATENCY_AVG, null, null, null, 0L,
                            QualityAccountRow.UNIT_MILLIS)
                    : QualityTrendPoint.amount(label, METRIC_LATENCY_AVG, pair[0], sample,
                            QualityAccountRow.UNIT_MILLIS));
            points.add(pair == null
                    ? new QualityTrendPoint(label, METRIC_LATENCY_P95, null, null, null, 0L,
                            QualityAccountRow.UNIT_MILLIS)
                    : QualityTrendPoint.amount(label, METRIC_LATENCY_P95, pair[1], sample,
                            QualityAccountRow.UNIT_MILLIS));
        }
        return points;
    }

    /**
     * Fidelity alert for the newest month, compared against the existing
     * retention-floor config key the producing feature already ships with.
     */
    private QualityAlertRow fidelityAlert(List<QualityTrendPoint> trend) {
        String thisMonth = YearMonth.now().toString();
        Double actual = null;
        for (QualityTrendPoint point : trend) {
            if (METRIC_FIDELITY.equals(point.metric()) && thisMonth.equals(point.month())) {
                actual = point.value();
                break;
            }
        }
        double floor = retentionFloorPercent();
        QualityAlertState state = actual == null ? QualityAlertState.NO_DATA
                : actual < floor ? QualityAlertState.BREACH : QualityAlertState.OK;
        return new QualityAlertRow(METRIC_FIDELITY, KEY_FIDELITY_RETENTION_FLOOR,
                Math.round(floor * 100.0d) / 100.0d, actual, state,
                SOURCE_DOC_FIDELITY);
    }

    /**
     * Judge alert from the calibration profile the judge stage already decides:
     * a failed qualification anywhere in the profile alerts; this read only
     * counts the published flags and never recomputes kappa.
     */
    private QualityAlertRow judgeAlert() {
        List<CalibrationGroupView> groups = judgeProfiles.profile(null, null, null);
        QualityAccountRow snapshot = judgeAccount();
        if (groups.isEmpty()) {
            return new QualityAlertRow(METRIC_JUDGE_AGREEMENT, "judge-calibration-profile",
                    null, snapshot.value(), QualityAlertState.NO_DATA,
                    SOURCE_JUDGE_CALIBRATION);
        }
        boolean breach = groups.stream().anyMatch(group -> !group.qualified());
        return new QualityAlertRow(METRIC_JUDGE_AGREEMENT, "judge-calibration-profile",
                null, snapshot.value(), breach ? QualityAlertState.BREACH : QualityAlertState.OK,
                SOURCE_JUDGE_CALIBRATION);
    }

    /** Floor as a percentage; a damaged stored value fails closed to the shipped default. */
    private double retentionFloorPercent() {
        String raw = configService.getValue(KEY_FIDELITY_RETENTION_FLOOR, SHIPPED_RETENTION_FLOOR);
        try {
            return Double.parseDouble(raw.trim()) * 100.0d;
        } catch (RuntimeException damaged) {
            return Double.parseDouble(SHIPPED_RETENTION_FLOOR) * 100.0d;
        }
    }

    private String resolveMonth(String month) {
        if (month == null || month.isBlank()) {
            return YearMonth.now().toString();
        }
        try {
            return YearMonth.parse(month.trim()).toString();
        } catch (DateTimeParseException bad) {
            throw new ServiceException("月份参数 month 需为 yyyy-MM 写法（正确示例 2026-11），收到的值是「"
                    + month + "」；请在查询参数 month 中改成该写法后重试。", 400)  // no-cjk-keep: the fallback sentence keeps its reader wording
                    .withMessageKey("quality.pipeline.month_format_invalid", month);
        }
    }

    private static double asDouble(Object raw) {
        return raw instanceof Number number ? number.doubleValue() : Double.parseDouble(raw.toString());
    }

    private static long asLong(Object raw) {
        if (raw == null) {
            return 0L;
        }
        if (raw instanceof Number number) {
            return number.longValue();
        }
        if (raw instanceof BigDecimal decimal) {
            return decimal.longValue();
        }
        return Long.parseLong(raw.toString());
    }
}
