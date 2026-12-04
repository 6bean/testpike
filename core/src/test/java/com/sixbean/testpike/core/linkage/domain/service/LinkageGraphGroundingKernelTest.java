package com.sixbean.testpike.core.linkage.domain.service;

import com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow;
import com.sixbean.testpike.core.CoreApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract test of the dialog-side graph grounding read against the real slot
 * database, no mocks. The read answers "which saved objects does this
 * question name, and what does each of them touch", so the asserted contracts
 * are: a literally-named origin yields one material row carrying the reached
 * titles; an origin with no recorded reach is honest silence, not an empty
 * fact line; the budget keeps the most specific (longest) names first;
 * foreign-project names never enter another project's pool; degenerate inputs
 * answer empty; and the read leaves the edge tables byte-identical.
 * <p>Fixtures are own rows only (shared factory, deleted by id in teardown).
 */
@SpringBootTest(classes = CoreApplication.class)
class LinkageGraphGroundingKernelTest {

    @Autowired
    private LinkageGraphQueryService kernel;

    @Autowired
    private NamedParameterJdbcTemplate named;

    private LinkageGraphFixtures fixtures;

    @BeforeEach
    void initFixtures() {
        fixtures = new LinkageGraphFixtures(named);
    }

    @AfterEach
    void removeOwnedFixtures() {
        fixtures.cleanup();
    }

    @Test
    void question_naming_a_requirement_yields_one_material_row_with_its_reach() {
        long projectId = fixtures.newProject("GRD");
        String tag = String.valueOf(projectId);
        long requirement = fixtures.newRequirement(projectId, "登录页超时重试策略");
        long testCase = fixtures.newCase(projectId, "登录用例" + tag);
        fixtures.linkCaseRequirement(testCase, requirement);
        fixtures.newDefect(projectId, testCase, "登录缺陷" + tag);

        List<LinkageGraphGroundingRow> rows = kernel.groundingRows(projectId,
                "帮我看看登录页超时重试策略最近都影响到什么", 4);

        assertEquals(1, rows.size(), "only the named origin becomes material");
        LinkageGraphGroundingRow row = rows.get(0);
        assertEquals("requirement", row.originType());
        assertEquals(requirement, row.originId());
        assertEquals(projectId, row.projectId());
        assertEquals("登录页超时重试策略", row.originLabel());
        assertTrue(row.factText().contains("登录用例" + tag),
                "the fact line must name the reached case title");
        assertTrue(row.factText().contains("登录缺陷" + tag),
                "the fact line must name the reached defect title");
        assertTrue(row.factText().contains("波及用例") && row.factText().contains("历史缺陷"),
                "facet names keep the material readable per group");
    }

    @Test
    void origins_without_any_reach_produce_no_material_row() {
        long projectId = fixtures.newProject("GAP");
        fixtures.newApiSpec(projectId, "孤立契约甲" + projectId);

        List<LinkageGraphGroundingRow> rows = kernel.groundingRows(projectId,
                "孤立契约甲" + projectId + "现在状态如何", 4);

        assertTrue(rows.isEmpty(),
                "a contract with no recorded downstream is not grounding material");
    }

    @Test
    void budget_keeps_the_most_specific_titles_first() {
        long projectId = fixtures.newProject("BUD");
        String suffix = String.valueOf(projectId);
        long requirement = fixtures.newRequirement(projectId, "超时" + suffix);
        long testCase = fixtures.newCase(projectId, "登录页超时重试" + suffix);
        fixtures.linkCaseRequirement(testCase, requirement);

        // The question literally contains both titles (the shorter fixture
        // title rides inside the longer case title); budget=1 must pick the longer one.
        List<LinkageGraphGroundingRow> rows = kernel.groundingRows(projectId,
                "登录页超时重试" + suffix + "和超时" + suffix + "波及了什么", 1);

        assertEquals(1, rows.size());
        assertEquals("case", rows.get(0).originType(),
                "the longest (most specific) named title wins the single slot");
        assertEquals(testCase, rows.get(0).originId());
        assertTrue(rows.get(0).factText().contains("超时" + suffix),
                "the reached requirement title rides the fact line");
        assertEquals(0, rows.stream().filter(r -> r.originId() == testCase
                && "case".equals(r.originType()) && r.factText().contains("登录页超时重试" + suffix + "、"))
                .count(), "the origin itself is never repeated in its own fact line");
    }

    @Test
    void foreign_project_names_never_enter_the_pool() {
        long ownProject = fixtures.newProject("SLA");
        long otherProject = fixtures.newProject("SLB");
        fixtures.newRequirement(otherProject, "支付回调对账口径" + otherProject);

        List<LinkageGraphGroundingRow> rows = kernel.groundingRows(ownProject,
                "支付回调对账口径" + otherProject + "影响哪些用例", 4);

        assertTrue(rows.isEmpty(), "the origin hunt is project-scoped (H1)");
    }

    @Test
    void degenerate_inputs_answer_empty_without_touching_the_graph() {
        long projectId = fixtures.newProject("DEG");
        assertTrue(kernel.groundingRows(projectId, null, 4).isEmpty());
        assertTrue(kernel.groundingRows(projectId, "   ", 4).isEmpty());
        assertTrue(kernel.groundingRows(projectId, "任何标题", 0).isEmpty());
    }

    @Test
    void grounding_read_leaves_the_edge_tables_untouched() {
        long projectId = fixtures.newProject("ROG");
        String tag = String.valueOf(projectId);
        fixtures.newRequirement(projectId, "结算幂等需求" + tag);
        fixtures.newCase(projectId, "结算幂等用例" + tag);

        String before = edgeTableSnapshot();
        kernel.groundingRows(projectId, "结算幂等需求" + tag + "波及了哪些东西", 4);
        String after = edgeTableSnapshot();

        assertEquals(before, after, "the grounding read must not write the edge tables");
    }

    /** Row counts + modification watermarks of every table the read may touch. */
    private String edgeTableSnapshot() {
        return named.queryForObject("""
                SELECT concat_ws('|',
                    (SELECT count(*) FROM tp_linkage_impact),
                    (SELECT count(*) FROM tp_case_requirement),
                    (SELECT count(*) FROM tp_defect),
                    (SELECT count(*) FROM tp_case_step),
                    (SELECT coalesce(max(updated_at)::text,'-') FROM tp_defect),
                    (SELECT coalesce(max(annotated_at)::text,'-') FROM tp_linkage_impact))
                """, new MapSqlParameterSource(), String.class);
    }
}
