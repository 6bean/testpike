package com.sixbean.testpike.core.testreport.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cases.api.dto.CaseCreateInput;
import com.sixbean.testpike.core.cases.api.dto.CaseInfo;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import com.sixbean.testpike.core.support.TokenFamilyFixtureScaffold;
import com.sixbean.testpike.core.testreport.api.dto.ReportDetailView;
import com.sixbean.testpike.core.testreport.api.dto.ReportGenerateInput;
import com.sixbean.testpike.core.testreport.api.dto.ReportRecordInfo;
import com.sixbean.testpike.common.evidence.EvidenceGradeLabels;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Grade-disclosure assertions for the generated test report (report
 * plane). The report must disclose the evidence-grade distribution of exactly
 * the cases it counts, using the shared 0..3 axis (tp_test_case.evidence_grade,
 * V552): 0 no evidence, 1 off-site self-report, 2 off-site attested, 3 platform
 * re-proof. Runs against the real shared dev database, no mocks.
 * <p>Covers: axis is always four buckets with zero-filled missing grades;
 * distribution sum equals the in-scope case count on the same row set the
 * results table uses; the persisted report_json replays the same disclosure;
 * a legacy report row without the field still loads as an empty disclosure
 * instead of failing.
 * <p>Shared-database discipline (R37): no blanket TRUNCATE. Projects live in
 * the TRg family swept plan-child-first at round open; teardown deletes only
 * this suite's tracked projects. tp_test_report has no FK into tp_project, so
 * it rides the extra-tables channel like the sibling report suite.
 */
@SpringBootTest(classes = CoreApplication.class)
class TestReportGradeDisclosureTest {

    @Autowired
    private TestReportService reportService;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private CaseService caseService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static final List<String> REPORT_EXTRA_TABLES = List.of("tp_test_report");

    /** Fixture lifecycle: per-run token family + tracked-project teardown. */
    private TokenFamilyFixtureScaffold fixture;

    @BeforeEach
    void openGradeFixture() {
        fixture = new TokenFamilyFixtureScaffold(jdbcTemplate, "TRg", REPORT_EXTRA_TABLES);
        fixture.open();
    }

    @AfterEach
    void sweepGradeFixture() {
        fixture.sweep();
    }

    private long createProject(String code) {
        return ProjectFixtureRig.create(jdbcTemplate, projectService, 1L, fixture.tracked(),
                "项目" + code, code);
    }

    private long createCase(long pid, String title) {
        CaseInfo info = caseService.create(1L, new CaseCreateInput(pid, title, "前置", "预期",
                1, 2, "web", 3, 3, 1, null, List.of()));
        return info.id();
    }

    private void setGrade(long caseId, int grade) {
        jdbcTemplate.update("UPDATE tp_test_case SET evidence_grade = ? WHERE id = ?", grade, caseId);
    }

    private long insertPlan(long pid, String name) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO tp_exec_plan (project_id, name, target_version, status, plan_start, plan_end, created_by)
                VALUES (?, ?, 'v1.0.0', 4, '2026-09-01', '2026-09-10', 1) RETURNING id
                """, Long.class, pid, name);
    }

    private void insertPlanCase(long planId, long caseId, int status) {
        jdbcTemplate.update(
                "INSERT INTO tp_plan_case (plan_id, case_id, assignee_id, status) VALUES (?, ?, 1, ?)",
                planId, caseId, status);
    }

    private ReportDetailView generateAndRead(long pid, long planId) {
        ReportRecordInfo record = reportService.generate(1L,
                new ReportGenerateInput(pid, 1, planId, null, null, null));
        return reportService.get(record.id());
    }

    @Test
    void 分级披露轴恒四档合计等于范围内用例数() {
        long pid = createProject(fixture.fam("A"));
        long planId = insertPlan(pid, "分级披露计划");
        long c0 = createCase(pid, "生成未跑用例");
        long c1 = createCase(pid, "站外自报用例");
        long c2 = createCase(pid, "站外实证用例");
        long c3 = createCase(pid, "平台复证用例");
        setGrade(c1, 1);
        setGrade(c2, 2);
        setGrade(c3, 3);
        insertPlanCase(planId, c0, 3);
        insertPlanCase(planId, c1, 3);
        insertPlanCase(planId, c2, 4);
        insertPlanCase(planId, c3, 3);

        ReportDetailView v = generateAndRead(pid, planId);

        assertNotNull(v.byEvidenceGrade(), "披露列必须在报告视图上在场");
        assertEquals(4, v.byEvidenceGrade().size(), "分级轴恒为 0..3 四档（缺档补零不缺席）");
        assertEquals(1, v.byEvidenceGrade().get(0).count(), "无证据=1");
        assertEquals(1, v.byEvidenceGrade().get(1).count(), "站外自报=1");
        assertEquals(1, v.byEvidenceGrade().get(2).count(), "站外实证=1");
        assertEquals(1, v.byEvidenceGrade().get(3).count(), "平台复证=1");
        int sum = v.byEvidenceGrade().stream().mapToInt(ReportDetailView.GradeCount::count).sum();
        assertEquals(v.scope().caseTotal(), sum, "披露合计=报告范围内用例数（口径同源）");
        assertTrue(v.byEvidenceGrade().get(3).label().contains("平台复证"),
                "分级名与全站词表一致：" + v.byEvidenceGrade().get(3).label());

        // The browser plane names the buckets from its own locale bundle, so the
        // payload must carry the numeric axis and not only the server label.
        for (int grade = 0; grade < 4; grade++) {
            assertEquals(grade, v.byEvidenceGrade().get(grade).grade().intValue(),
                    "披露桶必须携带分级数值，供界面按词表单源渲染");
            assertEquals(EvidenceGradeLabels.label(grade), v.byEvidenceGrade().get(grade).label(),
                    "服务端平面仍用共享词表出文案（导出面不依赖界面语言）");
        }
    }

    @Test
    void 缺档补零且披露合计恒等于报告范围用例数() {
        long pid = createProject(fixture.fam("B"));
        long planId = insertPlan(pid, "补零口径计划");
        long keep = createCase(pid, "唯一有证据用例");
        long gone = createCase(pid, "将被停用用例");
        setGrade(keep, 3);
        setGrade(gone, 2);
        insertPlanCase(planId, keep, 3);
        insertPlanCase(planId, gone, 1);

        ReportDetailView before = generateAndRead(pid, planId);
        assertEquals(1, before.byEvidenceGrade().get(2).count());
        assertEquals(1, before.byEvidenceGrade().get(3).count());
        assertEquals(0, before.byEvidenceGrade().get(0).count(), "缺档补零不缺席");
        assertEquals(0, before.byEvidenceGrade().get(1).count(), "缺档补零不缺席");

        // Disclosure is the grade view of the very rows the results table
        // counts, so both planes stay equal even when a case is soft-deleted
        // after being executed (the execution fact remains in the report).
        jdbcTemplate.update("UPDATE tp_test_case SET deleted = 1 WHERE id = ?", gone);
        ReportDetailView after = generateAndRead(pid, planId);
        assertEquals(4, after.byEvidenceGrade().size(), "轴恒四档");
        int sum = after.byEvidenceGrade().stream()
                .mapToInt(ReportDetailView.GradeCount::count).sum();
        assertEquals(after.results().total(), sum, "披露合计=结果表总用例数（同刀同源）");
        assertEquals(after.scope().caseTotal(), sum, "披露合计=范围用例数（同刀同源）");
    }

    @Test
    void 持久化回放披露一致且旧格式行零字段兼容() {
        long pid = createProject(fixture.fam("C"));
        long planId = insertPlan(pid, "回放兼容计划");
        long c = createCase(pid, "复证用例");
        setGrade(c, 3);
        insertPlanCase(planId, c, 3);

        ReportRecordInfo record = reportService.generate(1L,
                new ReportGenerateInput(pid, 1, planId, null, null, null));
        ReportDetailView fresh = reportService.get(record.id());
        String storedJson = jdbcTemplate.queryForObject(
                "SELECT report_json FROM tp_test_report WHERE id = ?", String.class, record.id());
        assertNotNull(storedJson);
        assertTrue(storedJson.contains("byEvidenceGrade"), "披露随报告快照持久化");

        ReportDetailView replay = reportService.get(record.id());
        assertEquals(fresh.byEvidenceGrade(), replay.byEvidenceGrade(), "回放披露与生成时一致");

        long legacyId = jdbcTemplate.queryForObject("""
                INSERT INTO tp_test_report (project_id, plan_id, title, range_type, range_label,
                                            report_json, status, created_by)
                VALUES (?, ?, '旧格式报告', 1, '计划旧档',
                        '{"scope":{"planName":"旧档","rangeLabel":"计划旧档","targetVersion":"","caseTotal":2,"planCount":1},"results":{"total":2,"notRun":0,"running":0,"passed":2,"failed":0,"skipped":0,"passRate":100.0,"unstableSkipped":0},"defectDist":{"total":0,"openCount":0,"bySeverity":[],"byStatus":[]},"envVersions":[],"conclusion":{"pass":true,"summary":"旧结论"}}',
                        1, 1) RETURNING id
                """, Long.class, pid, planId);
        ReportDetailView legacy = reportService.get(legacyId);
        assertEquals(List.of(), legacy.byEvidenceGrade(),
                "分级披露上线前生成的旧报告按空披露读取，不报错、不伪造数字");
        assertEquals(2, legacy.results().total(), "旧报告其余聚合照常回放");
    }

    @Test
    void 旧快照桶缺分级数值时保留服务端文案降级() {
        long pid = createProject(fixture.fam("D"));
        long planId = insertPlan(pid, "早期快照兼容计划");
        // Stored between the first disclosure release and the numeric axis: the
        // bucket carries the server-side wording but no grade value. The reader
        // must keep the wording instead of guessing a grade from its position.
        long legacyId = jdbcTemplate.queryForObject("""
                INSERT INTO tp_test_report (project_id, plan_id, title, range_type, range_label,
                                            report_json, status, created_by)
                VALUES (?, ?, '早期快照报告', 1, '计划早期档',
                        '{"scope":{"planName":"早期档","rangeLabel":"计划早期档","targetVersion":"","caseTotal":3,"planCount":1},"results":{"total":3,"notRun":0,"running":0,"passed":3,"failed":0,"skipped":0,"passRate":100.0,"unstableSkipped":0},"defectDist":{"total":0,"openCount":0,"bySeverity":[],"byStatus":[]},"byEvidenceGrade":[{"label":"无证据","count":1},{"label":"站外自报","count":1},{"label":"平台复证","count":1}],"envVersions":[],"conclusion":{"pass":true,"summary":"早期结论"}}',
                        1, 1) RETURNING id
                """, Long.class, pid, planId);

        ReportDetailView legacy = reportService.get(legacyId);
        assertEquals(3, legacy.byEvidenceGrade().size(), "早期快照的披露桶照常回放");
        assertTrue(legacy.byEvidenceGrade().stream().allMatch(g -> g.grade() == null),
                "缺分级数值时如实读为空，不按位置伪造");
        assertEquals("平台复证", legacy.byEvidenceGrade().get(2).label(),
                "服务端文案保留，界面退回该文案渲染");
        assertEquals(3, legacy.results().total(), "其余聚合不受影响");
    }
}
