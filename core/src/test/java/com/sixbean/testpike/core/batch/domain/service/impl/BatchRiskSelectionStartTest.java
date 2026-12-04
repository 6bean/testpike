package com.sixbean.testpike.core.batch.domain.service.impl;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.batch.api.dto.BatchChangeRef;
import com.sixbean.testpike.core.batch.api.dto.BatchCreateInput;
import com.sixbean.testpike.core.batch.api.dto.BatchInfo;
import com.sixbean.testpike.core.batch.api.dto.BatchStartResult;
import com.sixbean.testpike.core.batch.domain.service.BatchService;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.config.domain.component.ConfigCacheHolder;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.api.dto.ProjectEnvInput;
import com.sixbean.testpike.core.project.domain.service.ProjectEnvService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.script.api.dto.ScriptSaveInput;
import com.sixbean.testpike.core.script.domain.service.ScriptService;
import com.sixbean.testpike.core.session.fixture.CaseSessionFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Change-driven risk selection wiring on the batch start intake consumer
 * seam: a CI/API trigger that names changed objects must shrink
 * the run only under the hot-updatable risk-subset mode, disclose every
 * left-out member with a named basis, and never touch the legacy path.
 * <p>Contracts nailed here:
 * ① risk-subset mode + change set: only the higher-risk closure member runs,
 * the other lands in the skip list citing the cutline and the mode key, the
 * start message counts the skip and tp_exec_batch.skip_cases_json persists it;
 * ② full mode + change set: every member still runs (default seeded value,
 * zero drift for all current installs);
 * ③ no change refs: the selector is never consulted, start stays byte-for-byte
 * legacy even while risk-subset is configured.
 * <p>Real services against the chain-slot dev DB; fixtures live in a private
 * project purged afterwards (factory baseline untouched, no TRUNCATE), and the
 * two shared config keys are restored in @AfterEach.
 */
@SpringBootTest(classes = CoreApplication.class)
class BatchRiskSelectionStartTest {

    private static final AtomicLong SEQ = new AtomicLong();

    @Autowired
    private BatchService batchService;
    @Autowired
    private CaseService caseService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private ProjectEnvService projectEnvService;
    @Autowired
    private ScriptService scriptService;
    @Autowired
    private ConfigCacheHolder configCacheHolder;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long projectId;
    private long envId;

    private CaseSessionFixtures fixtures;

    @BeforeEach
    void seedTopology() {
        long tag = SEQ.incrementAndGet();
        String code = "RS" + System.currentTimeMillis() % 100000000L + tag;
        projectId = projectService.create(1L, new ProjectCreateInput(
                "风险选测项目" + code, code, "zh-CN", "P1", null));
        envId = projectEnvService.create(projectId, new ProjectEnvInput(
                "风险选测环境", 2, "http://127.0.0.1:8099", null, "web", "chromium", "v1.0.0"));
        fixtures = new CaseSessionFixtures(caseService, scriptService, jdbcTemplate);
    }

    @AfterEach
    void restoreSharedState() {
        jdbcTemplate.update("DELETE FROM tp_defect WHERE project_id = ?", projectId);
        setConfig("exec.selection.mode", "full");
        setConfig("exec.selection.subset-percent", "30");
        fixtures.purgeProjectFixtures(projectId);
    }

    /** Persisted value plus in-memory cache — the selector reads the cache first. */
    private void setConfig(String key, String value) {
        jdbcTemplate.update("UPDATE tp_sys_config SET config_value = ? WHERE config_key = ?",
                value, key);
        configCacheHolder.put(key, value);
    }

    private long scriptedCase(String title) {
        long caseId = fixtures.approvedCase(projectId, title, "rs-" + System.nanoTime());
        scriptService.save(new ScriptSaveInput(caseId, "v2",
                "{\"caseId\":" + caseId + ",\"steps\":[]}", 2));
        return caseId;
    }

    private BatchInfo draftBatch(String name, List<Long> caseIds) {
        return batchService.create(1L, new BatchCreateInput(projectId, name, envId, caseIds, null));
    }

    private long taskCount(long batchId) {
        Long v = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_exec_task WHERE batch_id = ?", Long.class, batchId);
        return v == null ? 0 : v;
    }

    private String skipJson(long batchId) {
        return jdbcTemplate.queryForObject(
                "SELECT COALESCE(skip_cases_json::text, '') FROM tp_exec_batch WHERE id = ?",
                String.class, batchId);
    }

    @Test
    void riskSubsetStartsOnlyClosureTopCaseAndDisclosesTheSkip() {
        setConfig("exec.selection.mode", "risk-subset");
        setConfig("exec.selection.subset-percent", "30");
        long hot = scriptedCase("热点用例");
        long cold = scriptedCase("冷门用例");
        // an open attributed defect lifts only the hot case above the cutline
        jdbcTemplate.update("INSERT INTO tp_defect (project_id, case_id, title, reporter_id)"
                + " VALUES (?, ?, '选测热点缺陷', 1)", projectId, hot);
        BatchInfo batch = draftBatch("子集披露批", List.of(hot, cold));

        BatchStartResult r = batchService.start(1L, batch.id(), null,
                List.of(new BatchChangeRef("case", hot), new BatchChangeRef("case", cold)));

        assertEquals(1, taskCount(batch.id()), "子集模式下仅高风险成员建任务");
        Long dispatched = jdbcTemplate.queryForObject(
                "SELECT case_id FROM tp_exec_task WHERE batch_id = ?", Long.class, batch.id());
        assertEquals(hot, dispatched, "执行的是闭包内高分成员");
        assertTrue(r.skipCases().stream().anyMatch(s -> s.caseId() == cold
                        && s.reason().contains("截断线") && s.reason().contains("exec.selection.mode")),
                "跳过行点名截断线与参数名：" + r.skipCases());
        assertTrue(r.skipCases().stream().noneMatch(s -> s.caseId() == hot),
                "被执行的成员不进跳过账：" + r.skipCases());
        assertTrue(r.message().contains("跳过 1 条"), "启动消息含跳过计数：" + r.message());
        assertTrue(skipJson(batch.id()).contains("截断线"), "跳过账持久化：" + skipJson(batch.id()));
    }

    @Test
    void fullModeWithChangeSetStillRunsEveryMember() {
        setConfig("exec.selection.mode", "full");
        long hot = scriptedCase("全量热点用例");
        long cold = scriptedCase("全量冷门用例");
        jdbcTemplate.update("INSERT INTO tp_defect (project_id, case_id, title, reporter_id)"
                + " VALUES (?, ?, '全量对照缺陷', 1)", projectId, hot);
        BatchInfo batch = draftBatch("全量零漂移批", List.of(hot, cold));

        BatchStartResult r = batchService.start(1L, batch.id(), null,
                List.of(new BatchChangeRef("case", hot), new BatchChangeRef("case", cold)));

        assertEquals(2, taskCount(batch.id()), "full 模式变更集不缩容");
        assertFalse(r.message().contains("截断线"), "无风险跳过噪音：" + r.message());
        assertTrue(skipJson(batch.id()).isEmpty() || !skipJson(batch.id()).contains("截断线"),
                "跳过账不落风险条目：" + skipJson(batch.id()));
    }

    @Test
    void legacyStartWithoutChangeRefsNeverConsultsSelector() {
        setConfig("exec.selection.mode", "risk-subset");
        long hot = scriptedCase("无变更集用例甲");
        long cold = scriptedCase("无变更集用例乙");
        BatchInfo batch = draftBatch("无变更集零漂移批", List.of(hot, cold));

        BatchStartResult r = batchService.start(1L, batch.id());

        assertEquals(2, taskCount(batch.id()), "无变更集时全部执行（旧行为）");
        assertFalse(r.message().contains("截断线"), "无变更集不产生选测噪音：" + r.message());
    }
}
