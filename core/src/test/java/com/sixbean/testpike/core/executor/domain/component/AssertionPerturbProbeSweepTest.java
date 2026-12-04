package com.sixbean.testpike.core.executor.domain.component;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.sched.domain.service.SchedulerRunNowService;
import com.sixbean.testpike.core.support.ExecProbeFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Trigger-face coverage of the assertion-validity mutation channel: one
 * scheduled sweep must reach every project that owns api-test-run scripts
 * through the planner (the mutation check runs without any human nudge),
 * the exec.perturb.enabled hot switch must stop the whole sweep in one
 * flip, and the sweep must stay manually triggerable from the scheduler
 * run-now registry.
 * <p>Contracts pinned here:
 * ① scheduler.sweep() dispatches perturb replay tasks for the seeded
 *    project through the single dispatch door — one perturb spec per task;
 * ② the disabled kill switch makes a full sweep dispatch nothing anywhere;
 * ③ the lock name "assertionPerturbProbeSweep" is a registered manual job.
 * <p>Real chain against the chain-slot DB. The sweep walks every project in
 * the database, so the round caps exec.perturb.batch-max to bound the blast
 * radius and removes only the task rows this test created (factory rows
 * stay untouched, R37). The config flip helper rides the shared
 * ExecProbeFixtures single source (no second implementation).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = "testpike.scheduling.enabled=true")
class AssertionPerturbProbeSweepTest {

    private static final String ENVELOPE_TWO_ROWS =
            "{\"kind\":\"api-test-run\",\"method\":\"GET\",\"urlPath\":\"/sample\","
                    + "\"assertions\":[{\"type\":\"status\",\"expect\":200},"
                    + "{\"type\":\"body\",\"path\":\"$.count\",\"expect\":5,\"op\":\"exact\"}]}";

    @Autowired
    private AssertionPerturbProbeScheduler scheduler;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private ConfigService configService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private SchedulerRunNowService runNowService;

    private long projectId;
    private Set<Long> probeTasksBeforeRound;

    @BeforeEach
    void seedProject() {
        String code = "APS" + System.currentTimeMillis() % 100000000L;
        projectId = projectService.create(1L, new ProjectCreateInput(
                "Assertion sweep fixture " + code, code, "zh-CN", "P1", null));
        jdbcTemplate.update("INSERT INTO tp_project_env (project_id, name, env_type, base_url) "
                + "VALUES (?, 'sweep-dev', 1, 'http://127.0.0.1:9')", projectId);
        long caseId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_test_case (case_no, project_id, title, status) "
                        + "VALUES (?, ?, 'Assertion sweep fixture case', 3) RETURNING id",
                Long.class, "APC" + code, projectId);
        jdbcTemplate.update("INSERT INTO tp_script (case_id, schema_version, action_json) "
                + "VALUES (?, 'v2', ?::jsonb)", caseId, ENVELOPE_TWO_ROWS);
        flipConfig("exec.perturb.enabled", "true");
        flipConfig("exec.perturb.sample-rate", "100");
        flipConfig("exec.perturb.batch-max", "2");
        probeTasksBeforeRound = probeTaskIds();
    }

    @AfterEach
    void removeRoundArtifacts() {
        Set<Long> created = probeTaskIds();
        created.removeAll(probeTasksBeforeRound);
        for (Long taskId : created) {
            jdbcTemplate.update("DELETE FROM tp_exec_task WHERE id = ?", taskId);
        }
        jdbcTemplate.update("DELETE FROM tp_script WHERE case_id IN "
                + "(SELECT id FROM tp_test_case WHERE project_id = ?)", projectId);
        jdbcTemplate.update("DELETE FROM tp_test_case WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_project_env WHERE project_id = ?", projectId);
        ExecProbeFixtures.purgeProject(jdbcTemplate, projectId);
        flipConfig("exec.perturb.enabled", "true");
        flipConfig("exec.perturb.sample-rate", "100");
        flipConfig("exec.perturb.batch-max", "20");
    }

    private void flipConfig(String key, String value) {
        ExecProbeFixtures.setConfigValue(jdbcTemplate, configService, key, value);
    }

    /** Ids of every dispatched probe replay task currently in the table. */
    private Set<Long> probeTaskIds() {
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT id FROM tp_exec_task WHERE action_json LIKE '%\"perturb\"%'", Long.class));
    }

    @Test
    void scheduledSweepDispatchesProbeTasksForSeededProject() {
        scheduler.sweep();
        List<String> envelopes = jdbcTemplate.queryForList(
                "SELECT action_json FROM tp_exec_task WHERE project_id = ? "
                        + "AND action_json LIKE '%\"perturb\"%' ORDER BY id",
                String.class, projectId);
        assertEquals(2, envelopes.size(), "one replay task per probeable assertion row");
        assertTrue(envelopes.stream().anyMatch(e -> e.contains("status_tamper")
                        && e.contains("\"target\":0")),
                "the status row rides status_tamper on row ordinal 0");
        assertTrue(envelopes.stream().anyMatch(e -> e.contains("boundary_flip")
                        && e.contains("\"target\":1")),
                "the integer body row rides boundary_flip on row ordinal 1");
    }

    @Test
    void killSwitchStopsTheWholeSweep() {
        flipConfig("exec.perturb.enabled", "false");
        Set<Long> before = probeTaskIds();
        scheduler.sweep();
        assertEquals(before, probeTaskIds(),
                "a disabled kill switch must stop the sweep across every project");
    }

    @Test
    void sweepIsRegisteredForManualRunNow() {
        assertTrue(runNowService.jobNames().contains("assertionPerturbProbeSweep"),
                "the mutation sweep stays one-click triggerable from the scheduler page");
    }
}
