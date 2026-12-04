package com.sixbean.testpike.core.defects.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.defects.api.dto.DefectCreateInput;
import com.sixbean.testpike.core.defects.api.dto.DefectLibraryInfo;
import com.sixbean.testpike.core.defects.api.dto.DefectRetestConclusionInput;
import com.sixbean.testpike.core.defects.api.dto.DefectRetestView;
import com.sixbean.testpike.core.defects.api.dto.DefectTransitionInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.CaseFixtureRig;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Retest loop contract: launching a batch builds exactly one case-linked plan
 * and reuses it while in flight; conclusions are archived newest-first, and only
 * the fixed conclusion moves the defect, through the state machine single
 * source.
 */
@SpringBootTest(classes = CoreApplication.class)
class DefectRetestServiceTest {

    @Autowired
    private DefectRetestService defectRetestService;

    @Autowired
    private DefectLibraryService defectLibraryService;

    @Autowired
    private CaseService caseService;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> trackedProjects = new ArrayList<>();

    @BeforeEach
    @AfterEach
    void cleanFixtureRows() {
        SharedDbFixtureSweep.defectCommentRowsOfProjects(jdbcTemplate, trackedProjects);
        SharedDbFixtureSweep.childRowsOfProjects(jdbcTemplate, "tp_plan_case", "plan_id",
                "tp_exec_plan", trackedProjects);
        jdbcTemplate.update("DELETE FROM tp_project_env WHERE project_id = ANY (?)",
                (Object) trackedProjects.toArray(new Long[0]));
        ProjectFixtureRig.sweep(jdbcTemplate, trackedProjects);
    }

    private long createProject(String code) {
        return ProjectFixtureRig.createSelfHealByCode(jdbcTemplate, projectService, 1L, trackedProjects, code);
    }

    private void createEnv(long projectId) {
        jdbcTemplate.update("INSERT INTO tp_project_env (project_id, name) VALUES (?, 'dev')",
                projectId);
    }

    private DefectLibraryInfo createDefect(long projectId, Long caseId) {
        return defectLibraryService.create(1L, new DefectCreateInput(projectId, caseId, null,
                "Retest target defect", "amount mismatch", 2, null, null, null));
    }

    @Test
    void test_initiate_builds_one_case_linked_plan_and_reuses_in_flight_batch() {
        long pid = createProject("RT1");
        long caseId = CaseFixtureRig.create(caseService, 1L, pid, "checkout coupon");
        createEnv(pid);
        DefectLibraryInfo defect = createDefect(pid, caseId);

        DefectRetestView first = defectRetestService.initiate(1L, defect.id());
        assertNotNull(first.planId(), "initiate creates a retest plan");
        assertTrue(!first.reused(), "first call is not a reuse");
        assertEquals(1, first.planStatus(), "the plan lands in draft state");
        Long planCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_exec_plan WHERE project_id = ?", Long.class, pid);
        assertEquals(1L, planCount, "exactly one plan row for the project");
        Long caseLinks = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_plan_case WHERE plan_id = ? AND case_id = ?",
                Long.class, first.planId(), caseId);
        assertEquals(1L, caseLinks, "the defect case is the retest case set");

        DefectRetestView second = defectRetestService.initiate(1L, defect.id());
        assertTrue(second.reused(), "in-flight batch is reused, not duplicated");
        assertEquals(first.planId(), second.planId(), "same plan id returned");
        planCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_exec_plan WHERE project_id = ?", Long.class, pid);
        assertEquals(1L, planCount, "no second plan row");
    }

    @Test
    void test_initiate_rejects_defect_without_case() {
        long pid = createProject("RT2");
        createEnv(pid);
        DefectLibraryInfo defect = createDefect(pid, null);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> defectRetestService.initiate(1L, defect.id()));
        assertTrue(ex.getMessage().contains("未关联用例"), ex.getMessage()); // no-cjk-keep: user-facing message
    }

    @Test
    void test_reproducible_and_inconclusive_keep_defect_status_and_stack_history() {
        long pid = createProject("RT3");
        long caseId = CaseFixtureRig.create(caseService, 1L, pid, "stock deduction");
        createEnv(pid);
        DefectLibraryInfo defect = createDefect(pid, caseId);
        defectRetestService.initiate(1L, defect.id());

        DefectRetestView afterRepro = defectRetestService.recordConclusion(1L, defect.id(),
                new DefectRetestConclusionInput(1, defect.version(), "still fails on step 2", null));
        assertEquals(1, afterRepro.history().size(), "first conclusion archived");
        assertEquals(1, afterRepro.history().get(0).conclusion());
        assertEquals(1, defectLibraryService.get(defect.id()).status(),
                "reproducible leaves the status untouched");

        DefectRetestView afterInconclusive = defectRetestService.recordConclusion(1L, defect.id(),
                new DefectRetestConclusionInput(3, null, "environment unavailable", "log-778"));
        assertEquals(2, afterInconclusive.history().size(), "second conclusion stacked");
        assertEquals(3, afterInconclusive.history().get(0).conclusion(), "newest first");
        assertEquals("log-778", afterInconclusive.history().get(0).evidence());
        assertEquals(1, defectLibraryService.get(defect.id()).status(),
                "inconclusive leaves the status untouched");
        assertNotNull(afterInconclusive.planId(), "history keeps the batch link");
    }

    @Test
    void test_fixed_conclusion_closes_defect_through_state_machine() {
        long pid = createProject("RT4");
        long caseId = CaseFixtureRig.create(caseService, 1L, pid, "order amount");
        createEnv(pid);
        DefectLibraryInfo defect = createDefect(pid, caseId);
        defect = defectLibraryService.transition(1L, defect.id(),
                new DefectTransitionInput(2, null, defect.version()));

        DefectRetestView view = defectRetestService.recordConclusion(1L, defect.id(),
                new DefectRetestConclusionInput(2, defect.version(), "verified on batch run 42", null));

        DefectLibraryInfo closed = defectLibraryService.get(defect.id());
        assertEquals(5, closed.status(), "fixed closes the defect");
        assertEquals("verified on batch run 42", closed.closedReason(), "reason carried to close");
        assertEquals(1, view.history().size());
        assertEquals(2, view.history().get(0).conclusion());
    }

    @Test
    void test_fixed_conclusion_requires_reason_and_fresh_version() {
        long pid = createProject("RT5");
        long caseId = CaseFixtureRig.create(caseService, 1L, pid, "refund flow");
        createEnv(pid);
        DefectLibraryInfo defect = createDefect(pid, caseId);

        ServiceException noReason = assertThrows(ServiceException.class,
                () -> defectRetestService.recordConclusion(1L, defect.id(),
                        new DefectRetestConclusionInput(2, defect.version(), "  ", null)));
        assertTrue(noReason.getMessage().contains("必须填写说明"), noReason.getMessage()); // no-cjk-keep: user-facing message

        ServiceException staleVersion = assertThrows(ServiceException.class,
                () -> defectRetestService.recordConclusion(1L, defect.id(),
                        new DefectRetestConclusionInput(2, defect.version() + 7, "done", null)));
        assertTrue(staleVersion.getMessage().contains("已被他人修改"), staleVersion.getMessage()); // no-cjk-keep: user-facing message
        assertEquals(1, defectLibraryService.get(defect.id()).status(), "rejected submissions change nothing");
    }

    @Test
    void test_history_is_capped() {
        long pid = createProject("RT6");
        long caseId = CaseFixtureRig.create(caseService, 1L, pid, "cap check");
        createEnv(pid);
        DefectLibraryInfo defect = createDefect(pid, caseId);

        for (int i = 0; i < 55; i++) {
            defectRetestService.recordConclusion(1L, defect.id(),
                    new DefectRetestConclusionInput(1, null, "round " + i, null));
        }
        DefectRetestView view = defectRetestService.view(defect.id());
        assertEquals(50, view.history().size(), "timeline stays bounded at 50 entries");
        assertEquals("round 54", view.history().get(0).reason(), "newest entry survives trimming");
    }
}
