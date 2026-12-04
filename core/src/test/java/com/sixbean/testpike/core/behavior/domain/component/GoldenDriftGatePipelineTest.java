package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineItem;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pipeline quality axis on the golden verdict ledger : the
 * document-to-requirements-to-cases pipeline is compared against a pinned
 * golden annotation set deterministically — recall, precision and the
 * hallucination (evidence-anchor-less) rate — and the verdict lands on the
 * SAME append-only ledger the behavior-domain axes use (no second ledger
 * table). The pass line derives from the existing hot-reload key
 * ai.doc.recall-floor; a relaxed floor passes the identical data, proving the
 * verdict follows the key and not a hard-coded bar. Axis isolation is pinned:
 * pipeline rows never leak into the route-axis page and the promotion gate
 * still reads only the template axis. Runs on the real slot DB (strict
 * testing: no mocks); rows tagged ut-pipe-domain are removed per case
 * (R37: factory tables are never truncated).
 */
@SpringBootTest(classes = CoreApplication.class)
class GoldenDriftGatePipelineTest {

    private static final String DOMAIN = "ut-pipe-domain";
    private static final String DIGEST = "a".repeat(64);

    @Autowired
    private GoldenDriftGate gate;

    @Autowired
    private ConfigCacheHolder configCache;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void pinFloor() {
        setFloor("0.85");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM tp_ai_golden_drift_verdict WHERE template_domain = ?", DOMAIN);
        setFloor(String.valueOf(GoldenDriftGate.SHIPPED_RECALL_FLOOR));
    }

    /** Write-through the config row AND the startup cache (ledger-test precedent). */
    private void setFloor(String value) {
        jdbc.update("UPDATE tp_sys_config SET config_value = ? WHERE config_key = ?",
                value, GoldenDriftGate.KEY_DOC_RECALL_FLOOR);
        configCache.put(GoldenDriftGate.KEY_DOC_RECALL_FLOOR, value);
    }

    private static List<String> expected(int n) {
        List<String> titles = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            titles.add("需求点 " + i);
        }
        return titles;
    }

    private static List<GoldenPipelineItem> produced(int matched, int extra, int unanchoredExtra) {
        List<GoldenPipelineItem> items = new ArrayList<>();
        for (int i = 1; i <= matched; i++) {
            // Normalization proof: different case / padding / trailing punctuation
            // must still match the annotated title.
            items.add(new GoldenPipelineItem("  需求点 " + i + "。 ", true));
        }
        for (int i = 0; i < extra - unanchoredExtra; i++) {
            items.add(new GoldenPipelineItem("标注外新条目 " + i, true));
        }
        for (int i = 0; i < unanchoredExtra; i++) {
            items.add(new GoldenPipelineItem("无锚条目 " + i, false));
        }
        return items;
    }

    private Map<String, Object> lastPipelineRow() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM tp_ai_golden_drift_verdict WHERE template_domain = ?"
                        + " AND comparison_kind = 'pipeline' ORDER BY id DESC LIMIT 1", DOMAIN);
        assertTrue(!rows.isEmpty(), "pipeline verdict row expected on the shared ledger");
        return rows.get(0);
    }

    @Test
    void semanticRecallDrivesPassWhileExactColumnsStayAudit() {
        // Same titles match only 4 of 10 exactly (40pp), which is far below the
        // 85 floor; the semantic reading of the same run covers 9.5 of 10, so
        // the verdict passes on semantic recall and both triples sit on the row.
        java.math.BigDecimal recall = new java.math.BigDecimal("95.00");
        java.math.BigDecimal precision = new java.math.BigDecimal("90.00");
        java.math.BigDecimal hallucination = new java.math.BigDecimal("12.50");
        boolean ok = gate.recordPipelineComparison(DOMAIN, "doc-extract", "V-old", "V-new",
                "pipe-pack", 3, DIGEST, expected(10), produced(4, 4, 1),
                new com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineSemanticRates(
                        recall, precision, hallucination), null);
        assertTrue(ok);
        Map<String, Object> row = lastPipelineRow();
        assertEquals(0, new java.math.BigDecimal("40.00")
                .compareTo((java.math.BigDecimal) row.get("recall_percent")));
        assertEquals(0, recall.compareTo((java.math.BigDecimal) row.get("semantic_recall_percent")));
        assertEquals(0, precision.compareTo((java.math.BigDecimal) row.get("semantic_precision_percent")));
        assertEquals(0, hallucination.compareTo((java.math.BigDecimal) row.get("semantic_hallucination_percent")));
        assertEquals(0, new java.math.BigDecimal("5.00")
                .compareTo((java.math.BigDecimal) row.get("drift_percent_pp")));
        assertEquals(1, ((Number) row.get("pass_flag")).intValue());
    }

    @Test
    void semanticBelowFloorStillFailsAndAbsentTripleFallsBackToExactRecall() {
        boolean ok = gate.recordPipelineComparison(DOMAIN, "doc-extract", "V-old", "V-new",
                "pipe-pack", 3, DIGEST, expected(10), produced(4, 4, 1),
                new com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineSemanticRates(
                        new java.math.BigDecimal("60.00"), new java.math.BigDecimal("55.00"),
                        new java.math.BigDecimal("0.00")), null);
        assertTrue(ok);
        Map<String, Object> semanticRow = lastPipelineRow();
        assertEquals(0, ((Number) semanticRow.get("pass_flag")).intValue());
        assertEquals(0, new java.math.BigDecimal("40.00")
                .compareTo((java.math.BigDecimal) semanticRow.get("drift_percent_pp")));

        gate.recordPipelineComparison(DOMAIN, "doc-extract", "V-old", "V-new",
                "pipe-pack", 3, DIGEST, expected(10), produced(4, 4, 1), null);
        Map<String, Object> fallbackRow = lastPipelineRow();
        assertNull(fallbackRow.get("semantic_recall_percent"),
                "an unavailable semantic route must leave the semantic columns empty, never guess");
        assertEquals(0, ((Number) fallbackRow.get("pass_flag")).intValue(),
                "exact judging stays authoritative when the semantic route is absent");
        assertEquals(0, new java.math.BigDecimal("60.00")
                .compareTo((java.math.BigDecimal) fallbackRow.get("drift_percent_pp")));
    }

    @Test
    void semanticRateOutsideZeroToHundredIsRefusedBeforeAnyWrite() {
        assertThrows(IllegalArgumentException.class, () -> gate.recordPipelineComparison(
                DOMAIN, "doc-extract", "V-old", "V-new", "pipe-pack", 3, DIGEST,
                expected(10), produced(4, 4, 1),
                new com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineSemanticRates(
                        new java.math.BigDecimal("120.00"), new java.math.BigDecimal("50.00"),
                        new java.math.BigDecimal("0.00")), null));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id FROM tp_ai_golden_drift_verdict WHERE template_domain = ?", DOMAIN);
        assertTrue(rows.isEmpty(), "a broken rate must not land a row");
    }

    @Test
    void pipelineComparisonMeasuresThreeRatesAndFailsBelowRecallFloor() {
        // 10 annotated, 7 recalled, 8 produced of which 1 has no evidence anchor.
        boolean ok = gate.recordPipelineComparison(DOMAIN, "doc-extract", "V-old", "V-new",
                "pipe-pack", 1, DIGEST, expected(10), produced(7, 1, 1), null);
        assertTrue(ok);
        Map<String, Object> row = lastPipelineRow();
        assertEquals(10, ((Number) row.get("sample_total")).intValue());
        assertEquals(3, ((Number) row.get("drifted_count")).intValue());
        assertEquals(0, new java.math.BigDecimal("70.00")
                .compareTo((java.math.BigDecimal) row.get("recall_percent")));
        assertEquals(0, new java.math.BigDecimal("87.50")
                .compareTo((java.math.BigDecimal) row.get("precision_percent")));
        assertEquals(0, new java.math.BigDecimal("12.50")
                .compareTo((java.math.BigDecimal) row.get("hallucination_percent")));
        // floor 0.85 -> at most 15pp of the golden set may stay uncovered.
        assertEquals(15, ((Number) row.get("threshold_pp")).intValue());
        assertEquals(0, ((Number) row.get("pass_flag")).intValue());
        // Template-axis version ids stay 0 on this axis (no phantom FK).
        assertEquals(0L, ((Number) row.get("candidate_version_id")).longValue());
        assertEquals("pipeline", row.get("comparison_kind"));
    }

    @Test
    void relaxedFloorPassesTheIdenticalReplay() {
        setFloor("0.5");
        gate.recordPipelineComparison(DOMAIN, "doc-extract", "V-old", "V-new",
                "pipe-pack", 1, DIGEST, expected(10), produced(7, 1, 1), "relaxed");
        Map<String, Object> row = lastPipelineRow();
        assertEquals(50, ((Number) row.get("threshold_pp")).intValue());
        assertEquals(1, ((Number) row.get("pass_flag")).intValue());
        assertEquals("relaxed", row.get("note"));
    }

    @Test
    void garbageFloorFallsBackToShippedDefault() {
        setFloor("not-a-number");
        gate.recordPipelineComparison(DOMAIN, "doc-extract", "V-old", "V-new",
                "pipe-pack", 1, DIGEST, expected(10), produced(9, 0, 0), null);
        Map<String, Object> row = lastPipelineRow();
        assertEquals(15, ((Number) row.get("threshold_pp")).intValue());
        assertEquals(1, ((Number) row.get("pass_flag")).intValue()); // miss 10pp <= 15pp
    }

    @Test
    void emptyAnnotationSetAndIdenticalAxisRefsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> gate.recordPipelineComparison(
                DOMAIN, "doc-extract", "V-old", "V-new", "pipe-pack", 1, DIGEST,
                List.of(), produced(3, 0, 0), null));
        assertThrows(IllegalArgumentException.class, () -> gate.recordPipelineComparison(
                DOMAIN, "doc-extract", "same", "same", "pipe-pack", 1, DIGEST,
                expected(4), produced(4, 0, 0), null));
        assertThrows(IllegalArgumentException.class, () -> gate.recordPipelineComparison(
                DOMAIN, "doc-extract", "V-old", "V-new", "pipe-pack", 1, "nope",
                expected(4), produced(4, 0, 0), null));
    }

    @Test
    void pipelinePageAndRoutePageStayAxisIsolated() {
        gate.recordPipelineComparison(DOMAIN, "doc-extract", "V-old", "V-new",
                "pipe-pack", 1, DIGEST, expected(4), produced(4, 0, 0), null);
        var pipePage = gate.pipelineVerdictsPage(DOMAIN, null, null, 1, 10);
        assertEquals(1, pipePage.rows().size());
        assertEquals("V-new", pipePage.rows().get(0).candidateRef());
        assertNotNull(pipePage.rows().get(0).recallPercent());
        var routePage = gate.routeVerdictsPage(DOMAIN, null, null, 1, 10);
        assertEquals(0, routePage.total());
        // The template-axis admission read never sees a pipeline row.
        assertNull(gate.latestVerdict(DOMAIN, 0L));
    }
}
