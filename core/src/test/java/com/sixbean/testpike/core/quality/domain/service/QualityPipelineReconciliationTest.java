package com.sixbean.testpike.core.quality.domain.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.behavior.api.dto.GoldenDriftPageView;
import com.sixbean.testpike.core.behavior.api.dto.GoldenDriftPair;
import com.sixbean.testpike.core.behavior.api.dto.GoldenDriftVerdict;
import com.sixbean.testpike.core.behavior.domain.component.GoldenDriftGate;
import com.sixbean.testpike.core.cost.api.dto.CostDimItem;
import com.sixbean.testpike.core.cost.api.dto.CostOverviewView;
import com.sixbean.testpike.core.cost.domain.service.CostService;
import com.sixbean.testpike.core.judge.api.dto.CalibrationGroupView;
import com.sixbean.testpike.core.judge.domain.service.JudgeCalibrationProfileService;
import com.sixbean.testpike.core.quality.api.dto.QualityAccountRow;
import com.sixbean.testpike.core.quality.api.dto.QualityAccountState;
import com.sixbean.testpike.core.quality.api.dto.QualityPipelineView;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * Reconciliation contract of the platform quality read against the ledgers it
 * restates, run on the real slot database without mocks.
 *
 * <p>What is pinned here: every account is present in one stable order; each
 * number equals the same figure computed straight from its own source (so the
 * dashboard can never disagree with the page that owns the account); an account
 * whose producing feature is missing says so instead of showing zero; a scope
 * with no rows answers zero samples rather than an error; and the read leaves
 * every ledger it touches byte-identical.
 */
@SpringBootTest(classes = CoreApplication.class)
class QualityPipelineReconciliationTest {

    /** Unknown project id: proves the scope filter narrows without ever failing. */
    private static final long ABSENT_PROJECT_ID = 9_999_999_999L;

    private static final List<String> EXPECTED_ORDER = List.of(
            "doc_fidelity", "element_anchor_coverage", "dialog_grounding_injection",
            "judge_agreement", "golden_route_pass_rate", "intent_selection_pass_rate", "compliance_tag_coverage",
            "mutation_kill_rate", "llm_cost_amount", "llm_call_count", "llm_latency_avg",
            "llm_latency_p95");

    @Autowired
    private QualityPipelineService pipeline;

    @Autowired
    private NamedParameterJdbcTemplate named;

    @Autowired
    private JudgeCalibrationProfileService judgeProfiles;

    @Autowired
    private GoldenDriftGate goldenDriftGate;

    @Autowired
    private CostService costService;

    @Autowired
    private com.sixbean.testpike.core.tags.domain.service.ComplianceFrameworkCoverageService complianceCoverage;

    @Test
    void answersEveryAccountInOneStableOrder() {
        QualityPipelineView view = pipeline.aggregate(null, null);

        assertEquals(EXPECTED_ORDER, view.accounts().stream().map(QualityAccountRow::metric).toList());
        assertEquals(YearMonth.now().toString(), view.month());
        assertNull(view.projectId());
        view.accounts().forEach(row -> {
            assertNotNull(row.source(), row.metric() + " must name the ledger it read");
            // The source is a stable locale-mapped key, not a physical table
            // name or a sentence: the dashboard prints it straight on screen.
            assertTrue(row.source().matches("[a-z][a-z0-9_]*"),
                    row.metric() + " source must be a plain ledger key, got: " + row.source());
            assertNotNull(row.state(), row.metric() + " must state its availability");
        });
    }

    @Test
    void fidelityMatchesItsLedgerSums() {
        QualityPipelineView view = pipeline.aggregate(null, null);
        Map<String, Object> direct = named.queryForMap(
                "SELECT COUNT(*) AS sample_rows, COALESCE(SUM(injected_tokens), 0) AS injected,"
                        + " COALESCE(SUM(source_tokens), 0) AS source FROM tp_doc_extract_fidelity",
                new MapSqlParameterSource());

        assertRate(view.account("doc_fidelity"),
                asLong(direct.get("injected")), asLong(direct.get("source")));
    }

    @Test
    void anchorCoverageMatchesLiveElementsExcludingRetired() {
        QualityPipelineView view = pipeline.aggregate(null, null);
        Map<String, Object> direct = named.queryForMap(
                "SELECT COUNT(*) AS total_elements,"
                        + " COUNT(*) FILTER (WHERE jsonb_array_length(anchors) > 0) AS anchored"
                        + " FROM tp_web_element WHERE state <> 3",
                new MapSqlParameterSource());

        assertRate(view.account("element_anchor_coverage"),
                asLong(direct.get("anchored")), asLong(direct.get("total_elements")));
    }

    @Test
    void groundingMatchesAnswersThatCarriedCiteFrames() {
        QualityPipelineView view = pipeline.aggregate(null, null);
        Map<String, Object> direct = named.queryForMap(
                "SELECT COUNT(*) AS answer_turns, COUNT(*) FILTER (WHERE EXISTS ("
                        + "SELECT 1 FROM tp_ai_chat_frame f WHERE f.message_id = m.id"
                        + " AND f.event_type = 'cite')) AS grounded_turns"
                        + " FROM tp_ai_chat_message m WHERE m.role = 'assistant'",
                new MapSqlParameterSource());

        assertRate(view.account("dialog_grounding_injection"),
                asLong(direct.get("grounded_turns")), asLong(direct.get("answer_turns")));
    }

    @Test
    void judgeAgreementEqualsThePublishedProfileWithoutRecomputingKappa() {
        QualityPipelineView view = pipeline.aggregate(null, null);
        List<CalibrationGroupView> groups = judgeProfiles.profile(null, null, null);
        QualityAccountRow row = view.account("judge_agreement");

        assertEquals((long) groups.size(), row.sampleSize());
        if (groups.isEmpty()) {
            assertEquals(QualityAccountState.NO_DATA, row.state());
            assertNull(row.value());
            return;
        }
        assertEquals(QualityAccountState.OK, row.state());
        double expected = groups.stream().mapToDouble(CalibrationGroupView::kappaPass).average()
                .orElse(0.0d) * 100.0d;
        assertEquals(round(expected), row.value(), 0.001d);
    }

    @Test
    void goldenPassRateEqualsTheReplayLedgerWindow() {
        QualityPipelineView view = pipeline.aggregate(null, null);
        GoldenDriftPageView page = goldenDriftGate.routeVerdictsPage(null, null, null, 1, 50);
        long windowRows = page.rows().size();
        long passedRows = page.rows().stream().filter(GoldenDriftVerdict::passed).count();
        QualityAccountRow row = view.account("golden_route_pass_rate");

        assertEquals(windowRows, row.sampleSize());
        if (windowRows == 0L) {
            assertEquals(QualityAccountState.NO_DATA, row.state());
            return;
        }
        assertEquals(QualityAccountState.OK, row.state());
        assertEquals(round(passedRows * 100.0d / windowRows), row.value(), 0.001d);
    }

    /**
     * The intent-selection account reads its own axis: a freshly recorded
     * selection verdict shows up in the selection tile, never in the route
     * tile. A catalog or prompt change that breaks tool picking therefore has
     * its own number and cannot hide behind, or inflate, the route rate.
     */
    @Test
    void selectionPassRateReadsOnlyTheSelectionAxis() {
        String domain = "selection-tile-contract-" + System.nanoTime();
        QualityAccountRow routeBefore = pipeline.aggregate(null, null).account("golden_route_pass_rate");
        try {
            goldenDriftGate.recordComparison(domain, "tool selection pack", "selection",
                    "route-a", "route-b", "selection-pack", 1, "b".repeat(64),
                    List.of(new GoldenDriftPair("utterance-1", "same", "same"),
                            new GoldenDriftPair("utterance-2", "same", "other")),
                    "selection tile contract");
            QualityPipelineView view = pipeline.aggregate(null, null);
            GoldenDriftPageView selectionPage =
                    goldenDriftGate.selectionVerdictsPage(null, null, null, 1, 50);
            GoldenDriftPageView routePage = goldenDriftGate.routeVerdictsPage(domain, null, null, 1, 50);
            QualityAccountRow row = view.account("intent_selection_pass_rate");

            assertTrue(selectionPage.rows().stream().anyMatch(v -> domain.equals(v.templateDomain())),
                    "the recorded verdict must land on the selection axis");
            assertEquals(0L, routePage.total(), "a selection verdict must never leak into the route axis");
            assertEquals(selectionPage.rows().size(), row.sampleSize());
            long passedRows = selectionPage.rows().stream().filter(GoldenDriftVerdict::passed).count();
            assertEquals(round(passedRows * 100.0d / row.sampleSize()), row.value(), 0.001d);
            assertEquals("golden_selection", row.source());
            assertEquals(routeBefore.sampleSize(),
                    view.account("golden_route_pass_rate").sampleSize(),
                    "recording a selection verdict must not move the route tile");
        } finally {
            named.update("DELETE FROM tp_ai_golden_drift_verdict"
                            + " WHERE template_domain = :domain AND comparison_kind = 'selection'",
                    new MapSqlParameterSource("domain", domain));
        }
    }

    @Test
    void mutationAccountStaysHonestWhileItsProducerIsMissing() {
        QualityAccountRow row = pipeline.aggregate(null, null).account("mutation_kill_rate");

        assertEquals(QualityAccountState.AWAITING_SOURCE, row.state());
        assertNull(row.value(), "an unmeasured stage must never be shown as a zero");
        assertEquals(0L, row.sampleSize());
        assertTrue(row.source().contains("mutation"), "the row must name what is still missing");
    }

    @Test
    void complianceTagCoverageEquatesTheTagCoverageColumn() {
        com.sixbean.testpike.core.tags.api.dto.ComplianceFrameworkCoverage column =
                complianceCoverage.coverage(null);
        QualityAccountRow row = pipeline.aggregate(null, null).account("compliance_tag_coverage");
        long total = column.taggedCases() + column.untaggedCases();

        assertEquals(column.taggedCases(), row.numerator());
        assertEquals(total, row.denominator());
        assertEquals("tag_linkage", row.source());
        assertEquals(total == 0L ? QualityAccountState.NO_DATA : QualityAccountState.OK, row.state());
    }

    @Test
    void costMatchesTheSameMonthReadOfTheCostLedger() {
        String month = YearMonth.now().toString();
        QualityPipelineView view = pipeline.aggregate(null, month);
        CostOverviewView overview = costService.overview(month, null);
        CostDimItem total = overview == null ? null : overview.total();
        double amount = total == null || total.amount() == null ? 0.0d : total.amount().doubleValue();
        long calls = total == null ? 0L : total.calls();

        assertEquals(month, view.month());
        assertEquals(round(amount), view.account("llm_cost_amount").value(), 0.001d);
        assertEquals((double) calls, view.account("llm_call_count").value(), 0.001d);
        assertEquals(QualityAccountRow.UNIT_CURRENCY, view.account("llm_cost_amount").unit());
        // The billing month travels with view.month() (asserted above); the
        // source line is a stable ledger key mapped to a readable name by the
        // locale, so it never repeats the month or leaks the table name.
        assertEquals("llm_usage", view.account("llm_cost_amount").source());
    }

    @Test
    void anUnknownProjectAnswersZeroSamplesInsteadOfFailing() {
        QualityPipelineView view = pipeline.aggregate(ABSENT_PROJECT_ID, null);

        assertEquals(ABSENT_PROJECT_ID, view.projectId());
        assertEquals(QualityAccountState.NO_DATA, view.account("doc_fidelity").state());
        assertEquals(0L, view.account("element_anchor_coverage").sampleSize());
        assertEquals(0L, view.account("dialog_grounding_injection").sampleSize());
        assertEquals(0L, view.account("llm_call_count").sampleSize());
    }

    /**
     * The scoped fidelity read must reach rows on both planes: a document
     * anchor directly, and a question-generation row through its job ledger
     * when the temporary document is already gone. Same joins, same filter.
     */
    @Test
    void scopedFidelityMatchesTheTwoPlaneProjectJoin() {
        List<Long> candidates = named.query(
                "SELECT d.project_id FROM tp_doc_extract_fidelity f"
                        + " JOIN tp_document d ON d.id = f.ref_document_id"
                        + " WHERE f.source_tokens > 0 LIMIT 1",
                new MapSqlParameterSource(), (rs, rowNum) -> rs.getLong(1));
        Assumptions.assumeTrue(!candidates.isEmpty(),
                "needs at least one document-anchored fidelity row on this database");
        Long project = candidates.get(0);

        QualityPipelineView view = pipeline.aggregate(project, null);
        Map<String, Object> direct = named.queryForMap(
                "SELECT COALESCE(SUM(f.injected_tokens), 0) AS injected,"
                        + " COALESCE(SUM(f.source_tokens), 0) AS source"
                        + " FROM tp_doc_extract_fidelity f"
                        + " LEFT JOIN tp_document doc ON doc.id = f.ref_document_id"
                        + " LEFT JOIN tp_qa_gen_job job ON job.id = f.ref_qa_job_id"
                        + " LEFT JOIN tp_document jobdoc ON jobdoc.id = job.document_id"
                        + " WHERE COALESCE(doc.project_id, jobdoc.project_id) = :projectId",
                new MapSqlParameterSource("projectId", project));

        assertRate(view.account("doc_fidelity"),
                asLong(direct.get("injected")), asLong(direct.get("source")));
    }

    @Test
    void theReadLeavesEveryLedgerItTouchesUntouched() {
        Map<String, Object> before = ledgerFingerprint();
        pipeline.aggregate(null, null);
        pipeline.aggregate(ABSENT_PROJECT_ID, null);
        Map<String, Object> after = ledgerFingerprint();

        assertEquals(before, after, "the quality read is pure: no ledger row may move");
    }

    @Test
    void latencyAccountsRecomputeFromTheUsageSampleLedger() {
        QualityPipelineView view = pipeline.aggregate(null, null);
        String month = view.month();
        Map<String, Object> direct = named.queryForMap(
                "SELECT COUNT(*) AS sample_rows, AVG(latency_ms) AS avg_ms,"
                        + " PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95_ms"
                        + " FROM tp_llm_usage_sample"
                        + " WHERE created_at >= CAST(:from AS timestamp)"
                        + " AND created_at < CAST(:to AS timestamp)"
                        + " AND latency_ms IS NOT NULL",
                new MapSqlParameterSource()
                        .addValue("from", YearMonth.parse(month).atDay(1).atStartOfDay().toString())
                        .addValue("to", YearMonth.parse(month).atEndOfMonth()
                                .plusDays(1).atStartOfDay().toString()));
        long sample = asLong(direct.get("sample_rows"));
        QualityAccountRow avg = view.account("llm_latency_avg");
        QualityAccountRow p95 = view.account("llm_latency_p95");
        assertNotNull(avg);
        assertNotNull(p95);
        assertEquals("millis", avg.unit());
        assertEquals(sample, avg.sampleSize());
        assertEquals(sample, p95.sampleSize());
        if (sample == 0L) {
            assertEquals(QualityAccountState.NO_DATA, avg.state());
            assertNull(avg.value());
        } else {
            assertEquals(QualityAccountState.OK, avg.state());
            assertEquals(round(((Number) direct.get("avg_ms")).doubleValue()), avg.value(), 0.001d);
            assertEquals(round(((Number) direct.get("p95_ms")).doubleValue()), p95.value(), 0.001d);
        }
        QualityAccountRow scoped = pipeline.aggregate(ABSENT_PROJECT_ID, month)
                .account("llm_latency_avg");
        assertEquals(0L, scoped.sampleSize());
        assertEquals(QualityAccountState.NO_DATA, scoped.state());
    }

    private Map<String, Object> ledgerFingerprint() {
        return named.queryForMap("SELECT"
                + " (SELECT COUNT(*) FROM tp_doc_extract_fidelity) AS fidelity_rows,"
                + " (SELECT COALESCE(MAX(updated_at), TIMESTAMP '1970-01-01 00:00:00')"
                + "   FROM tp_doc_extract_fidelity) AS fidelity_stamp,"
                + " (SELECT COUNT(*) FROM tp_web_element) AS element_rows,"
                + " (SELECT COALESCE(MAX(updated_at), TIMESTAMP '1970-01-01 00:00:00')"
                + "   FROM tp_web_element) AS element_stamp,"
                + " (SELECT COUNT(*) FROM tp_ai_chat_frame) AS frame_rows,"
                + " (SELECT COALESCE(MAX(created_at), TIMESTAMP '1970-01-01 00:00:00')"
                + "   FROM tp_ai_chat_frame) AS frame_stamp,"
                + " (SELECT COUNT(*) FROM tp_ai_golden_drift_verdict) AS golden_rows,"
                + " (SELECT COUNT(*) FROM tp_llm_usage_sample) AS usage_rows",
                new MapSqlParameterSource());
    }

    private void assertRate(QualityAccountRow row, long numerator, long denominator) {
        assertEquals(numerator, row.numerator() == null ? -1L : row.numerator(),
                row.metric() + " numerator must match its source");
        assertEquals(denominator, row.denominator() == null ? -1L : row.denominator(),
                row.metric() + " denominator must match its source");
        assertEquals(denominator, row.sampleSize());
        if (denominator == 0L) {
            assertEquals(QualityAccountState.NO_DATA, row.state());
            assertNull(row.value());
            return;
        }
        assertEquals(QualityAccountState.OK, row.state());
        assertEquals(round(numerator * 100.0d / denominator), row.value(), 0.001d);
    }

    private static double round(double raw) {
        return Math.round(raw * 100.0d) / 100.0d;
    }

    private static long asLong(Object raw) {
        return raw instanceof Number number ? number.longValue() : Long.parseLong(raw.toString());
    }
}
