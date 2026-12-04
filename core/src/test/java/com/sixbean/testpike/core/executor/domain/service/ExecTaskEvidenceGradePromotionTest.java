package com.sixbean.testpike.core.executor.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cases.api.dto.CaseCreateInput;
import com.sixbean.testpike.core.cases.api.dto.CaseInfo;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.executor.api.dto.ClaimTaskView;
import com.sixbean.testpike.core.executor.api.dto.ExecResultInput;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskCreateInput;
import com.sixbean.testpike.core.executor.api.dto.ExecTaskInfo;
import com.sixbean.testpike.core.executor.api.dto.ExecutorRegisterInput;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.api.dto.ProjectEnvInput;
import com.sixbean.testpike.core.project.domain.service.ProjectEnvService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.ExecProbeFixtures;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Wiring contract for the on-site evidence-grade promotion: the relay hook
 * must actually run inside the result relay chain, not only as a component
 * in isolation (static binding assertions cannot catch an unwired hook —
 * same discipline as the probe-writeback relay hooks). Every scenario drives
 * the real service chain on the slot DB: live project/case creation, task
 * claim, terminal result relay; only the probe-run account is settled
 * directly (the writeback component owns that shape, proven in its own
 * contract suite).
 * <p>Grading rule under test: a functional case run relaying {@code pass}
 * raises the case to grade 3 when the newest applied probe run killed every
 * applied assertion probe; a surviving probe or a non-pass verdict never
 * raises. The promoter semantics themselves belong to
 * {@code CaseEvidenceGradePromoterTest}; this class pins placement and
 * ordering only (after the probe writeback, same transaction, same-run
 * notes settled before they are read).
 */
@SpringBootTest(classes = CoreApplication.class)
class ExecTaskEvidenceGradePromotionTest {

    private static final String FIXTURE_PROJECT_NAME = "升型接线项目";

    private static final String ACTION_JSON =
            "{\"version\":\"v2\",\"steps\":[{\"action\":\"goto\",\"target\":{\"url\":\"http://demo.local/login\"}}]}";

    @Autowired
    private ExecTaskService execTaskService;
    @Autowired
    private com.sixbean.testpike.core.executor.domain.service.ExecutorService executorService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private CaseService caseService;
    @Autowired
    private ProjectEnvService projectEnvService;

    private long projectId;
    private long caseId;

    // Fixture-scoped teardown: the name-family sweep resolves this suite's
    // fixed-name project and walks the FK graph (tp_exec_task is in the
    // default project-keyed set, so probe-run task rows settle their
    // cascading fidelity rows too). No blanket TRUNCATE.
    @BeforeEach
    @AfterEach
    void cleanTables() {
        SharedDbFixtureSweep.byProjectNameFamily(jdbcTemplate, List.of(),
                List.of(FIXTURE_PROJECT_NAME));
        jdbcTemplate.update("DELETE FROM tp_executor WHERE name LIKE 'ex-egwire-%'");
    }

    /** Creates the project/env/case fixture, then one claimed functional task ready for relay. */
    private ExecTaskInfo claimedFunctionalTask(String executorSeq) {
        String code = "EGL" + System.nanoTime() % 100000;
        projectId = projectService.create(1L, new ProjectCreateInput(FIXTURE_PROJECT_NAME,
                code, "zh-CN", "P1", null));
        long envId = projectEnvService.create(projectId, new ProjectEnvInput(
                "测试环境", 2, "http://demo.local", null, "web", "chromium", "v1"));
        CaseInfo info = caseService.create(1L, new CaseCreateInput(projectId, "升型接线用例",
                "前置", "预期", 1, 2, "web", 3, null, 1, null, List.of()));
        caseId = info.id();
        long taskId = execTaskService.create(new ExecTaskCreateInput(projectId, caseId, "v2",
                ACTION_JSON, envId));
        long executorId = executorService.register(new ExecutorRegisterInput(
                "ex-egwire-" + executorSeq, null, null, "web", "chromium", 4, "1.0.0", 0));
        ClaimTaskView view = execTaskService.claim(executorId);
        assertNotNull(view, "the executor must claim the seeded functional task");
        assertEquals(taskId, view.taskId());
        return execTaskService.get(taskId);
    }

    private int grade() {
        Integer value = jdbcTemplate.queryForObject(
                "SELECT evidence_grade FROM tp_test_case WHERE id = ?", Integer.class, caseId);
        return value == null ? -1 : value;
    }

    @Test
    void passRelayAfterFullyKilledProbeRunRaisesCaseToGrade3() {
        ExecTaskInfo task = claimedFunctionalTask("1");
        ExecProbeFixtures.settleProbeRun(jdbcTemplate, projectId, caseId, 1, 1);

        execTaskService.submitResult(new ExecResultInput(task.id(), task.claimToken(), "pass",
                null, null, null, null, 500, "ok"));

        assertEquals(3, grade(),
                "a passed functional relay whose probe run killed every applied "
                        + "assertion must raise the case to grade 3 through the relay chain");
    }

    @Test
    void passRelayWithSurvivingProbeKeepsGradeUnraised() {
        ExecTaskInfo task = claimedFunctionalTask("2");
        ExecProbeFixtures.settleProbeRun(jdbcTemplate, projectId, caseId, 1, 0);

        execTaskService.submitResult(new ExecResultInput(task.id(), task.claimToken(), "pass",
                null, null, null, null, 400, "ok"));

        assertEquals(0, grade(),
                "an applied probe that survived the mutation run means the assertion "
                        + "does not pin its data, so the relay must never raise the grade");
    }

    @Test
    void failRelayNeverRaisesEvenWithKilledProbe() {
        ExecTaskInfo task = claimedFunctionalTask("3");
        ExecProbeFixtures.settleProbeRun(jdbcTemplate, projectId, caseId, 1);

        execTaskService.submitResult(new ExecResultInput(task.id(), task.claimToken(), "fail",
                2, "元素未找到：locator=#submit-btn 在页面 login 不存在", null, null, 300, "boom"));

        assertEquals(0, grade(),
                "only a passed relay carries platform re-proof; a failed run keeps the grade where it is");
    }
}
