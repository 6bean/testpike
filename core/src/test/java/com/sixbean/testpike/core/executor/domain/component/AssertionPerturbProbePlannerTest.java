package com.sixbean.testpike.core.executor.domain.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.config.domain.service.ConfigService;
import com.sixbean.testpike.core.executor.api.dto.AssertionPerturbProbePlan;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.ExecProbeFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Assertion-validity probe planner : reads
 * the projects api-test-run case envelopes, maps every probeable assertion
 * row onto one perturbation family, samples rows deterministically
 * (stride = round(100 / sample-rate)) and dispatches one replay task per
 * selected row through ExecTaskService.create — the single dispatch door, so
 * the production-env refusal and the blacklist guard stay enforced by
 * that door alone and never re-implemented here.
 * <p>Contracts nailed here:
 * ① family mapping: status rows go to status_tamper on $.status; body rows
 * whose path starts with $ take the expect-value shape (integer
 * boundary_flip / decimal precision_trunc / array array_clear / other
 * field_null); the families allow-list demotes an off family to field_null
 * and skips the row when field_null is off as well;
 * ② one task per selected row: envelope carries perturb:[{family,path,
 * target=row ordinal inside the cases assertion list}];
 * ③ honest zero planes: disabled switch, zero rate, non api envelopes and
 * unprobeable rows dispatch nothing (skipped counted for rows inside api
 * envelopes, not for foreign scripts);
 * ④ batch-max truncates the planned stream; a create refusal (prod env)
 * counts as skipped and never breaks the round.
 * <p>Real chain against the chain-slot DB: the project is created through
 * the live service, case/script/env rows are direct inserts (the planner
 * only reads them), every switch flip goes through the ConfigService write
 * path so the in-memory cache stays honest, and teardown rides the shared
 * purge fixture (dup account, single source).
 */
@SpringBootTest(classes = CoreApplication.class)
class AssertionPerturbProbePlannerTest {

    private static final AtomicLong SEQ = new AtomicLong();

    @Autowired
    private AssertionPerturbProbePlanner planner;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private ConfigService configService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;

    private long projectId;
    private long envId;

    @BeforeEach
    void seedProject() {
        long tag = SEQ.incrementAndGet();
        String code = "APP" + System.currentTimeMillis() % 100000000L + tag;
        projectId = projectService.create(1L, new ProjectCreateInput(
                "断言扰动探针项目" + code, code, "zh-CN", "P1", null));
        envId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_project_env (project_id, name, env_type, base_url) "
                        + "VALUES (?, 'probe-dev', 1, 'http://127.0.0.1:9') RETURNING id",
                Long.class, projectId);
    }

    @AfterEach
    void removeFixtures() {
        jdbcTemplate.update("DELETE FROM tp_exec_task WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_script WHERE case_id IN "
                + "(SELECT id FROM tp_test_case WHERE project_id = ?)", projectId);
        jdbcTemplate.update("DELETE FROM tp_test_case WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_project_env WHERE project_id = ?", projectId);
        ExecProbeFixtures.purgeProject(jdbcTemplate, projectId);
        // Switch flips must not leak into sibling tests: restore factory posture.
        setValue("exec.perturb.enabled", "true");
        setValue("exec.perturb.sample-rate", "100");
        setValue("exec.perturb.families", "");
        setValue("exec.perturb.batch-max", "20");
    }

    /** Config flips ride the shared fixture single source (no second copy). */
    private void setValue(String key, String value) {
        ExecProbeFixtures.setConfigValue(jdbcTemplate, configService, key, value);
    }

    private long addCase(String actionJson) {
        long caseId = jdbcTemplate.queryForObject(
                "INSERT INTO tp_test_case (case_no, project_id, title, status) "
                        + "VALUES (?, ?, '扰动探针夹具用例', 3) RETURNING id",
                Long.class, "APC" + System.currentTimeMillis() % 100000000L + SEQ.incrementAndGet(),
                projectId);
        jdbcTemplate.update("INSERT INTO tp_script (case_id, schema_version, action_json) "
                + "VALUES (?, 'v2', ?::jsonb)", caseId, actionJson);
        return caseId;
    }

    private static Map<String, Object> statusRow(int expect) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("type", "status");
        row.put("expect", expect);
        return row;
    }

    private static Map<String, Object> bodyRow(String path, Object expect, String op) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("type", "body");
        row.put("path", path);
        row.put("expect", expect);
        row.put("op", op);
        return row;
    }

    private String apiEnvelope(List<Map<String, Object>> assertions) {
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("kind", "api-test-run");
            envelope.put("method", "GET");
            envelope.put("urlPath", "/sample");
            envelope.put("assertions", assertions);
            return objectMapper.writeValueAsString(envelope);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Dispatched probe specs in task order: "family:target:path" one per row. */
    private List<String> dispatchedSpecs() {
        List<String> specs = new ArrayList<>();
        for (String actionJson : jdbcTemplate.queryForList(
                "SELECT action_json::text FROM tp_exec_task WHERE project_id = ? ORDER BY id",
                String.class, projectId)) {
            try {
                JsonNode perturb = objectMapper.readTree(actionJson).path("perturb");
                assertEquals(1, perturb.size(), "one task probes exactly one assertion row");
                JsonNode spec = perturb.get(0);
                specs.add(spec.path("family").asText() + ":" + spec.path("target").asInt()
                        + ":" + spec.path("path").asText());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return specs;
    }

    /** The standard six-row api envelope: five probeable rows (row ordinal
     *  0..4 map status_tamper / boundary_flip / precision_trunc /
     *  array_clear / field_null) plus one body row whose path lacks the $
     *  anchor (never probeable, honest skip). */
    private long seedProbeableCase() {
        return addCase(apiEnvelope(List.of(
                statusRow(200),
                bodyRow("$.count", 5, "exact"),
                bodyRow("$.price", 1.5, "exact"),
                bodyRow("$.items", List.of(), "range"),
                bodyRow("$.name", "widget", "contains"),
                bodyRow("name", "x", "exact"))));
    }

    @Test
    void fullRateDispatchesOneTaskPerProbeableRowWithMappedFamilies() {
        seedProbeableCase();
        AssertionPerturbProbePlan plan = planner.planForProject(projectId);
        assertEquals(5, plan.planned());
        assertEquals(1, plan.skipped());
        assertEquals(List.of(
                "status_tamper:0:$.status",
                "boundary_flip:1:$.count",
                "precision_trunc:2:$.price",
                "array_clear:3:$.items",
                "field_null:4:$.name"), dispatchedSpecs());
    }

    @Test
    void dispatchedProbeTasksRideTheApiTestWorker() {
        seedProbeableCase();
        planner.planForProject(projectId);
        // The executor picks the worker purely by task_type; api-test envelopes
        // left at the default 1 die in the browser worker with "no executable
        // steps" and the replay never reaches the target site.
        List<Integer> types = jdbcTemplate.queryForList(
                "SELECT task_type FROM tp_exec_task WHERE project_id = ? ORDER BY id",
                Integer.class, projectId);
        assertEquals(List.of(4, 4, 4, 4, 4), types);
        // Stored script envelopes never carry the run-time policy: the api
        // worker fails closed (SSRF guard) unless the dispatch bakes it.
        Integer unbaked = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_exec_task WHERE project_id = ?"
                        + " AND action_json::text NOT LIKE '%execPolicy%'",
                Integer.class, projectId);
        assertEquals(0, unbaked);
    }

    @Test
    void samplingStrideKeepsEveryOtherRowDeterministically() {
        seedProbeableCase();
        setValue("exec.perturb.sample-rate", "50");
        AssertionPerturbProbePlan plan = planner.planForProject(projectId);
        assertEquals(3, plan.planned());
        assertEquals(List.of(
                "status_tamper:0:$.status",
                "precision_trunc:2:$.price",
                "field_null:4:$.name"), dispatchedSpecs());
    }

    @Test
    void batchMaxTruncatesThePlannedStream() {
        seedProbeableCase();
        setValue("exec.perturb.batch-max", "2");
        AssertionPerturbProbePlan plan = planner.planForProject(projectId);
        assertEquals(2, plan.planned());
        assertEquals(List.of(
                "status_tamper:0:$.status",
                "boundary_flip:1:$.count"), dispatchedSpecs());
    }

    @Test
    void disabledSwitchAndZeroRatePlanNothing() {
        seedProbeableCase();
        setValue("exec.perturb.enabled", "false");
        assertEquals(0, planner.planForProject(projectId).planned());
        setValue("exec.perturb.enabled", "true");
        setValue("exec.perturb.sample-rate", "0");
        assertEquals(0, planner.planForProject(projectId).planned());
        assertEquals(0, dispatchedSpecs().size());
    }

    @Test
    void allowListDemotesOffFamiliesAndSkipsWhenFieldNullIsOffToo() {
        seedProbeableCase();
        setValue("exec.perturb.families", "array_clear");
        AssertionPerturbProbePlan plan = planner.planForProject(projectId);
        // Every non-array_clear choice demotes to field_null, which the list
        // also closes, so those four rows are skipped; the $-less row was
        // never probeable and counts skipped too. Only array_clear rides.
        assertEquals(1, plan.planned());
        assertEquals(5, plan.skipped());
        assertEquals(List.of("array_clear:3:$.items"), dispatchedSpecs());
    }

    @Test
    void allowListKeepsListedFamiliesAndDowngradesTheRestToFieldNull() {
        seedProbeableCase();
        setValue("exec.perturb.families", "status_tamper,field_null");
        AssertionPerturbProbePlan plan = planner.planForProject(projectId);
        assertEquals(5, plan.planned());
        assertEquals(List.of(
                "status_tamper:0:$.status",
                "field_null:1:$.count",
                "field_null:2:$.price",
                "field_null:3:$.items",
                "field_null:4:$.name"), dispatchedSpecs());
    }

    @Test
    void foreignScriptEnvelopesAreHonestlyUnplanned() {
        addCase("{\"actions\":[{\"action\":\"goto\",\"url\":\"https://demo\"}]}");
        AssertionPerturbProbePlan plan = planner.planForProject(projectId);
        assertEquals(0, plan.planned());
        assertEquals(0, dispatchedSpecs().size());
    }

    @Test
    void productionEnvRefusalCountsAsSkipAndNeverBreaksTheRound() {
        seedProbeableCase();
        // The dispatch door refuses production envs ( single enforcement
        // point): the planner must fold the refusal into its skipped count.
        jdbcTemplate.update("UPDATE tp_project_env SET env_type = 4, name = 'probe-prod' "
                + "WHERE id = ?", envId);
        AssertionPerturbProbePlan plan = planner.planForProject(projectId);
        assertEquals(0, plan.planned());
        assertEquals(0, dispatchedSpecs().size());
        assertTrue(plan.skipped() >= 5);
    }
}
