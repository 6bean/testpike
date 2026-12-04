package com.sixbean.testpike.core.linkage.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.common.linkage.GraphImpactNode;
import com.sixbean.testpike.common.linkage.LinkageGraphImpact;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract test of the unified knowledge-graph read kernel against the real
 * slot database, no mocks. The kernel is the read side of "which requirements,
 * cases, page elements and historical defects does this object touch", so the
 * asserted contracts are: every structural hop reaches, the audit path names
 * the hop each row came from, foreign-project rows never leak into the answer
 * (the impact ledger stores no project column — the segment must come from the
 * object rows themselves), refusals name the offending value, and the whole
 * read leaves the five edge tables byte-identical.
 * <p>Fixtures are own rows only (unique names by nanoTime, deleted by id in
 * teardown; never a factory-table wipe).
 */
@SpringBootTest(classes = CoreApplication.class)
class LinkageGraphQueryKernelTest {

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

    private long newProject(String tag) { return fixtures.newProject(tag); }

    private long newRequirement(long projectId, String title) { return fixtures.newRequirement(projectId, title); }

    private long newCase(long projectId, String title) { return fixtures.newCase(projectId, title); }

    private void linkCaseRequirement(long caseId, long requirementId) { fixtures.linkCaseRequirement(caseId, requirementId); }

    private void addStep(long caseId, String description, String anchorJson) { fixtures.addStep(caseId, description, anchorJson); }

    private long newElement(long projectId, String name) { return fixtures.newElement(projectId, name); }

    private long newDefect(long projectId, long caseId, String title) { return fixtures.newDefect(projectId, caseId, title); }

    private long newApiSpec(long projectId, String name) { return fixtures.newApiSpec(projectId, name); }

    private void addImpactRow(String upstreamType, long upstreamId, String downstreamType, long downstreamId) {
        fixtures.addImpactRow(upstreamType, upstreamId, downstreamType, downstreamId);
    }

    private Optional<GraphImpactNode> find(List<GraphImpactNode> nodes, long id) {
        return LinkageGraphFixtures.find(nodes, id);
    }

    /** One project with the full picture hanging on a requirement. */
    private long[] fixtureRequirementWeb(long projectId, String tag) {
        long requirement = newRequirement(projectId, "登录需求" + tag);
        long testCase = newCase(projectId, "登录用例" + tag);
        linkCaseRequirement(testCase, requirement);
        addStep(testCase, "点击按钮",
                "{\"kind\":\"elem\",\"ref\":\"LoginButton" + tag + "\"}");
        long element = newElement(projectId, "LoginButton" + tag);
        long defect = newDefect(projectId, testCase, "登录缺陷" + tag);
        return new long[]{requirement, testCase, element, defect};
    }

    @Test
    void requirement_origin_reaches_case_element_and_defect_with_hop_audit() {
        long projectId = newProject("REQ");
        String tag = String.valueOf(projectId);
        long[] f = fixtureRequirementWeb(projectId, tag);

        LinkageGraphImpact answer = kernel.queryGraph("requirement", f[0]);

        assertEquals(projectId, answer.projectId());
        assertEquals(1, answer.requirements().size());
        assertEquals("origin", find(answer.requirements(), f[0]).orElseThrow().viaPath());
        assertEquals("requirement->cases", find(answer.cases(), f[1]).orElseThrow().viaPath());
        assertEquals("cases->elements", find(answer.elements(), f[2]).orElseThrow().viaPath());
        assertEquals("cases->defects", find(answer.defects(), f[3]).orElseThrow().viaPath());
        assertTrue(find(answer.cases(), f[1]).orElseThrow().label().contains("登录用例" + tag),
                "case label must name the case title for display");
    }

    @Test
    void api_spec_origin_follows_the_recorded_impact_ledger_downstream() {
        long projectId = newProject("SPEC");
        long spec = newApiSpec(projectId, "gi-spec-" + System.nanoTime());
        long testCase = newCase(projectId, "契约波及用例");
        addImpactRow("api_spec", spec, "case", testCase);
        long defect = newDefect(projectId, testCase, "契约波及缺陷");
        // noise: a ledger row of another downstream kind stays counted, not listed
        addImpactRow("api_spec", spec, "mock_stub", 987654321L);

        LinkageGraphImpact answer = kernel.queryGraph("api_spec", spec);

        assertEquals(2, answer.impactLedgerRows());
        GraphImpactNode reached = find(answer.cases(), testCase).orElseThrow();
        assertEquals("impact-ledger", reached.viaPath());
        assertEquals("cases->defects", find(answer.defects(), defect).orElseThrow().viaPath());
        assertTrue(answer.requirements().isEmpty() && answer.elements().isEmpty());
    }

    @Test
    void element_origin_reaches_anchor_and_dialect_cases() {
        long projectId = newProject("ELEM");
        String name = "SearchBox" + System.nanoTime();
        long element = newElement(projectId, name);
        long anchorCase = newCase(projectId, "锚点用例");
        addStep(anchorCase, "输入关键词", "{\"kind\":\"elem\",\"refs\":[\"" + name + "\"]}");
        long dialectCase = newCase(projectId, "方言用例");
        addStep(dialectCase, "点击 {{ELEM:" + name + "}} 后检索", null);
        long unrelatedCase = newCase(projectId, "无关用例");
        addStep(unrelatedCase, "只看列表", null);

        LinkageGraphImpact answer = kernel.queryGraph("web_element", element);

        assertEquals("origin", find(answer.elements(), element).orElseThrow().viaPath());
        assertEquals("element->cases", find(answer.cases(), anchorCase).orElseThrow().viaPath());
        assertEquals("element->cases", find(answer.cases(), dialectCase).orElseThrow().viaPath());
        assertFalse(find(answer.cases(), unrelatedCase).isPresent());
    }

    @Test
    void defect_and_case_origins_return_their_own_neighbourhood() {
        long projectId = newProject("CASE");
        String tag = String.valueOf(projectId);
        long[] f = fixtureRequirementWeb(projectId, tag);

        LinkageGraphImpact fromCase = kernel.queryGraph("case", f[1]);
        assertEquals("origin", find(fromCase.cases(), f[1]).orElseThrow().viaPath());
        assertEquals("cases->requirements", find(fromCase.requirements(), f[0]).orElseThrow().viaPath());
        assertEquals("cases->elements", find(fromCase.elements(), f[2]).orElseThrow().viaPath());

        LinkageGraphImpact fromDefect = kernel.queryGraph("defect", f[3]);
        assertEquals("origin", find(fromDefect.defects(), f[3]).orElseThrow().viaPath());
        assertEquals("defect->case", find(fromDefect.cases(), f[1]).orElseThrow().viaPath());
    }

    @Test
    void foreign_project_rows_never_leak_into_the_answer() {
        long ownProject = newProject("SLICE-A");
        long[] f = fixtureRequirementWeb(ownProject, "-A");
        long otherProject = newProject("SLICE-B");
        long[] g = fixtureRequirementWeb(otherProject, "-B");
        // the two projects deliberately share the element name (the -A/-B tag
        // above differs; this one reproduces the real-world name collision)
        long collidingElement = newElement(otherProject, "LoginButton-A");
        long collidingCase = newCase(otherProject, "他项目同元素用例");
        addStep(collidingCase, "点击按钮", "{\"kind\":\"elem\",\"ref\":\"LoginButton-A\"}");

        LinkageGraphImpact answer = kernel.queryGraph("requirement", f[0]);

        assertFalse(find(answer.cases(), g[1]).isPresent(), "foreign case leaked");
        assertFalse(find(answer.elements(), g[2]).isPresent(), "foreign element leaked");
        assertFalse(find(answer.defects(), g[3]).isPresent(), "foreign defect leaked");
        assertFalse(find(answer.cases(), collidingCase).isPresent(), "same-name foreign case leaked");
        assertFalse(find(answer.elements(), collidingElement).isPresent(), "same-name foreign element leaked");
        answer.cases().forEach(n -> assertEquals(ownProject, n.projectId()));
        answer.elements().forEach(n -> assertEquals(ownProject, n.projectId()));
    }

    @Test
    void unsupported_kind_and_missing_origin_are_refused_naming_the_value() {
        ServiceException unsupported = assertThrows(ServiceException.class,
                () -> kernel.queryGraph("dashboard", 1L));
        assertTrue(unsupported.getMessage().contains("dashboard"),
                "refusal must name the offending kind");

        ServiceException missing = assertThrows(ServiceException.class,
                () -> kernel.queryGraph("case", 999_999_999L));
        assertTrue(missing.getMessage().contains("999999999"),
                "refusal must name the missing origin id");
    }

    @Test
    void kernel_reads_leave_the_five_edge_tables_untouched() {
        long projectId = newProject("RO");
        String tag = String.valueOf(projectId);
        long[] f = fixtureRequirementWeb(projectId, tag);

        String before = edgeTableSnapshot();
        kernel.queryGraph("requirement", f[0]);
        kernel.queryGraph("web_element", f[2]);
        String after = edgeTableSnapshot();

        assertEquals(before, after, "graph read must not write the edge tables");
    }

    /** Row counts + modification watermarks of every table the kernel may touch. */
    private String edgeTableSnapshot() {
        return named.queryForObject("""
                SELECT concat_ws('|',
                    (SELECT count(*) FROM tp_linkage_impact),
                    (SELECT count(*) FROM tp_change_linkage),
                    (SELECT count(*) FROM tp_case_requirement),
                    (SELECT count(*) FROM tp_defect),
                    (SELECT count(*) FROM tp_web_element),
                    (SELECT count(*) FROM tp_case_step),
                    (SELECT coalesce(max(updated_at)::text,'-') FROM tp_defect),
                    (SELECT coalesce(max(updated_at)::text,'-') FROM tp_web_element),
                    (SELECT coalesce(max(annotated_at)::text,'-') FROM tp_linkage_impact))
                """, new MapSqlParameterSource(), String.class);
    }
}
