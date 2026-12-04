package com.sixbean.testpike.core.cases.domain.component;

import com.sixbean.testpike.common.webelement.PrototypeHonestyMarks;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cases.api.dto.CaseCreateInput;
import com.sixbean.testpike.core.cases.api.dto.CaseInfo;
import com.sixbean.testpike.core.cases.api.dto.CaseStepInput;
import com.sixbean.testpike.core.cases.domain.service.CaseServiceImpl;
import com.sixbean.testpike.core.webelement.domain.component.WebElementPageKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic honesty marks on the steps plane (save-door backfill).
 * <p>The stage-2 prompt can only speak of library elements known BEFORE
 * generation, while the picture doors book this script's controls after it
 * — so the first-round wording mark is structurally unreachable and the
 * backfill owns it. Three shapes verified here:
 * ① prototype candidates booked on the goto page, no execution evidence ->
 * the steps navigating that page land the shared literal in description;
 * ② no candidates at all -> zero writes;
 * ③ replay stays byte-stable (single occurrence, updated_at frozen, R28)
 * and confirmed elements are never marked.
 * <p>Runs against the live slot database through the real chain (no mock);
 * transactional so seeded rows leave zero residue (R37).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = "testpike.scheduling.enabled=false")
@Transactional
class CaseStepHonestyMarkBackfillTest {

    private static final String PAGE = "https://honesty-backfill.test/detail";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private CaseServiceImpl caseService;

    @Autowired
    private CaseStepHonestyMarkBackfill backfill;

    @Autowired
    private WebElementPageKeys pageKeys;

    private long projectId;

    @BeforeEach
    void seedProject() {
        projectId = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(id), 0) + 943000 FROM tp_project", Long.class);
        jdbcTemplate.update("INSERT INTO tp_project (id, name, code) OVERRIDING SYSTEM VALUE VALUES (?, ?, ?)",
                projectId, "honesty mark project", "HON-BF-" + projectId);
    }

    private long createdCase() {
        CaseInfo created = caseService.create(1L, new CaseCreateInput(projectId,
                "补标验收用例", "前置", "预期", 1, 2, "web", 1, null, null, null,
                List.of(new CaseStepInput(1, "打开原型页", 0, null),
                        new CaseStepInput(2, "点击提交控件", 1, null))));
        return created.id();
    }

    /** Ledger row in the exact shape the picture doors leave (page key normalised). */
    private void bookElement(String name, int state, boolean prototype) {
        jdbcTemplate.update(
                "INSERT INTO tp_web_element (project_id, name, page_key, anchors, state, evidence) "
                        + "VALUES (?, ?, ?, '[]'::jsonb, ?, ?::jsonb)",
                projectId, name, pageKeys.pageKey(PAGE), state,
                prototype ? "{\"source\":\"prototype\",\"imageId\":7}" : null);
    }

    private String actionJson() {
        return """
                {"steps":[
                  {"stepNo":1,"action":"goto","target":{"url":"%s"}},
                  {"stepNo":2,"action":"click","target":{"locator":"{{ELEM:submit-btn}}"},
                   "description":"点击提交控件"}
                ]}""".formatted(PAGE);
    }

    private List<String> descriptionsOf(long caseId) {
        return jdbcTemplate.queryForList(
                "SELECT coalesce(description,'') FROM tp_case_step WHERE case_id = ? ORDER BY step_no",
                String.class, caseId);
    }

    private LocalDateTime stepUpdatedAt(long caseId, int stepNo) {
        return jdbcTemplate.queryForObject(
                "SELECT updated_at FROM tp_case_step WHERE case_id = ? AND step_no = ?",
                LocalDateTime.class, caseId, stepNo);
    }

    private String mark() {
        return PrototypeHonestyMarks.UNMEASURED_MARK;
    }

    @Test
    void unmeasuredPrototypePageMarksNavigatingStepsNotTheGotoItself() {
        long caseId = createdCase();
        bookElement("submit-btn", 0, true);
        assertEquals(1, backfill.backfill(caseId, actionJson()),
                "only the step operating on the unmeasured prototype page is rewritten");
        List<String> rows = descriptionsOf(caseId);
        assertFalse(rows.get(0).contains(mark()),
                "the navigation step itself carries no element claim and stays byte-identical");
        assertTrue(rows.get(1).contains(mark()),
                "a step touching a page with unmeasured prototype candidates lands the literal");
    }

    @Test
    void emptyLedgerBooksNothingAndWritesNothing() {
        long caseId = createdCase();
        List<String> before = descriptionsOf(caseId);
        assertEquals(0, backfill.backfill(caseId, actionJson()));
        assertEquals(before, descriptionsOf(caseId),
                "no prototype candidates -> the steps plane stays untouched");
    }

    @Test
    void replayIsIdempotentAndFreezesTimestamps() {
        long caseId = createdCase();
        bookElement("submit-btn", 0, true);
        assertEquals(1, backfill.backfill(caseId, actionJson()));
        LocalDateTime touchedAt = stepUpdatedAt(caseId, 2);
        assertEquals(0, backfill.backfill(caseId, actionJson()),
                "an identical document replaying through the door writes nothing (R28)");
        assertEquals(touchedAt, stepUpdatedAt(caseId, 2),
                "replay must not bump tp_case_step.updated_at");
        String marked = descriptionsOf(caseId).get(1);
        assertEquals(1, countOccurrences(marked, mark()),
                "backfill never stacks a second mark on one description");
    }

    @Test
    void confirmedPrototypeRowsAreNotMarked() {
        long caseId = createdCase();
        bookElement("submit-btn", 1, true);
        assertEquals(0, backfill.backfill(caseId, actionJson()),
                "promotion to confirmed is execution evidence -> the honesty mark no longer applies");
        assertFalse(descriptionsOf(caseId).get(1).contains(mark()));
    }

    @Test
    void stepCitingOnlyConfirmedElementsIsSkipped() {
        long caseId = createdCase();
        bookElement("proto-ctl", 0, true);
        bookElement("submit-btn", 1, false);
        assertEquals(0, backfill.backfill(caseId, actionJson()),
                "a step whose every cited element is confirmed is not annotated even when "
                        + "other unmeasured candidates share the page");
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int at = text.indexOf(needle);
        while (at >= 0) {
            count++;
            at = text.indexOf(needle, at + needle.length());
        }
        return count;
    }
}
