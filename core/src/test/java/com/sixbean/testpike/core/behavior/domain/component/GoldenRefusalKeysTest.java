package com.sixbean.testpike.core.behavior.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.behavior.api.dto.GoldenDriftPair;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Golden pack and drift-gate refusals must carry the dictionary key with its
 * positional values so the requirement page and the prompt template page
 * render each sentence in the reader's language; the Chinese sentence stays
 * as the readable fallback. Runs on the real slot DB (no mocks); every
 * fixture row is tagged and removed by tag afterwards (factory tables are
 * never truncated).
 */
@SpringBootTest(classes = CoreApplication.class)
class GoldenRefusalKeysTest {

    private static final String TAG = "ut-i18n-golden";

    @Autowired
    private GoldenPackLedger ledger;

    @Autowired
    private GoldenDriftGate gate;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM tp_ai_golden_drift_verdict WHERE template_domain = ?", TAG);
        jdbc.update("DELETE FROM tp_prompt_template WHERE domain = ?", TAG);
    }

    private static void assertRefusalKey(ValidationException refusal, String expectedKey,
                                         Object... expectedParams) {
        assertNotNull(refusal.refusalKey(),
                "refusal must carry a dictionary key: " + refusal.getMessage());
        assertEquals(expectedKey, refusal.refusalKey().key());
        assertArrayEquals(expectedParams, refusal.refusalKey().params());
    }

    @Test
    void packRejectsNonPositiveProject() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> ledger.build(0L, "ut pack", null));
        assertRefusalKey(refusal, "behavior.golden_pack.project_required");
    }

    @Test
    void packRejectsBlankName() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> ledger.build(1L, "   ", null));
        assertRefusalKey(refusal, "behavior.golden_pack.name_required");
    }

    @Test
    void packRejectsOverlongName() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> ledger.build(1L, "x".repeat(GoldenPackLedger.MAX_NAME_LENGTH + 1), null));
        assertRefusalKey(refusal, "behavior.golden_pack.name_too_long", GoldenPackLedger.MAX_NAME_LENGTH);
    }

    @Test
    void packRejectsProjectWithoutEntries() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> ledger.build(999999931L, "ut empty pack", null));
        assertRefusalKey(refusal, "behavior.golden_pack.no_entries");
    }

    @Test
    void promotionBlockedWithoutReplayVerdict() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> gate.requirePromotionAdmission(999999932L, TAG, TAG));
        assertRefusalKey(refusal, "behavior.golden_drift.admission_no_verdict",
                TAG, GoldenDriftGate.KEY_THRESHOLD);
    }

    @Test
    void promotionBlockedByDriftAboveThreshold() {
        long control = insertTemplateRow(1);
        long candidate = insertTemplateRow(2);
        gate.recordComparison(TAG, TAG, candidate, control, TAG + "-pack", 1, "a".repeat(64),
                List.of(new GoldenDriftPair("sample-1", "control-shape", "candidate-shape")),
                "fixture replay");

        ValidationException refusal = assertThrows(ValidationException.class,
                () -> gate.requirePromotionAdmission(candidate, TAG, TAG));
        assertNotNull(refusal.refusalKey(),
                "refusal must carry a dictionary key: " + refusal.getMessage());
        assertEquals("behavior.golden_drift.admission_drift_exceeded", refusal.refusalKey().key());
        Object[] params = refusal.refusalKey().params();
        assertEquals(5, params.length);
        assertEquals(TAG, params[0]);
        assertEquals(GoldenDriftGate.KEY_THRESHOLD, params[3]);
        assertEquals(String.valueOf(GoldenDriftGate.SHIPPED_DEFAULT_PP), params[4]);
    }

    private long insertTemplateRow(int version) {
        Long id = jdbc.queryForObject(
                "INSERT INTO tp_prompt_template (name, domain, version, content, status) "
                        + "VALUES (?, ?, ?, 'fixture body', 1) RETURNING id",
                Long.class, TAG + "-tpl", TAG, version);
        assertNotNull(id);
        return id;
    }
}
