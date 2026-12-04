package com.sixbean.testpike.core.tags.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.tags.api.dto.ComplianceFrameworkBucket;
import com.sixbean.testpike.core.tags.api.dto.ComplianceFrameworkCoverage;
import com.sixbean.testpike.core.tags.api.dto.TagInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Read column contract for the compliance framework spread.
 *
 * <p>The column must answer three questions without inventing numbers: every
 * shipped framework entry stays in the legend with a zero when unused, cases
 * carrying several entries are counted once per entry but only once in the
 * coverage numerator, and the untagged remainder stays in its own bucket so no
 * case silently disappears from the totals.
 */
@SpringBootTest(classes = CoreApplication.class)
class ComplianceFrameworkCoverageTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private TagService tagService;

    @Autowired
    private ComplianceFrameworkCoverageService coverageService;

    private final List<Long> projectIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (Long projectId : projectIds) {
            jdbcTemplate.update("""
                    DELETE FROM tp_case_tag
                     WHERE case_id IN (SELECT id FROM tp_test_case WHERE project_id = ?)
                    """, projectId);
        }
        TagProjectFixtureSupport.tearDownProjects(jdbcTemplate, projectIds);
    }

    private long createProject(String code) {
        return TagProjectFixtureSupport.createProject(projectService, jdbcTemplate, projectIds, code);
    }

    private long createCase(long projectId, String caseNo) {
        jdbcTemplate.update("INSERT INTO tp_test_case (case_no, project_id, title) VALUES (?, ?, ?)",
                caseNo, projectId, "Coverage " + caseNo);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM tp_test_case WHERE case_no = ? AND project_id = ?",
                Long.class, caseNo, projectId);
    }

    private void linkCase(long caseId, long tagId) {
        jdbcTemplate.update("INSERT INTO tp_case_tag (case_id, tag_id) VALUES (?, ?)",
                caseId, tagId);
    }

    private long businessTag(long projectId, String name) {
        jdbcTemplate.update("INSERT INTO tp_tag_dict (project_id, name, type, namespace) VALUES (?, ?, ?, ?)",
                projectId, name, 1, 1);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM tp_tag_dict WHERE project_id = ? AND name = ?",
                Long.class, projectId, name);
    }

    @Test
    void zeroFillsShippedEntriesAndKeepsUntaggedSeparate() {
        List<TagInfo> vocabulary = tagService.listCompliance();
        assertFalse(vocabulary.isEmpty(), "shipped compliance vocabulary must be seeded");

        long projectId = createProject("COVFILL");
        long tagged = createCase(projectId, "COVFILL-1");
        createCase(projectId, "COVFILL-2");
        createCase(projectId, "COVFILL-3");
        linkCase(tagged, vocabulary.get(0).id());

        ComplianceFrameworkCoverage coverage = coverageService.coverage(projectId);

        assertEquals(1L, coverage.taggedCases());
        assertEquals(2L, coverage.untaggedCases());
        assertEquals(0.333, coverage.taggedRate());
        assertEquals(vocabulary.size(), coverage.entries().size(),
                "every shipped entry stays in the legend, unused ones included");
        assertEquals(vocabulary.get(0).name(), coverage.entries().get(0).name());
        assertEquals(1L, coverage.entries().get(0).caseCount());
        for (ComplianceFrameworkBucket entry : coverage.entries()) {
            if (!entry.name().equals(vocabulary.get(0).name())) {
                assertEquals(0L, entry.caseCount(), entry.name() + " has no links yet");
            }
        }
    }

    @Test
    void countsOneCaseOncePerEntryAndOnceForCoverage() {
        List<TagInfo> vocabulary = tagService.listCompliance();
        assertTrue(vocabulary.size() >= 2, "the shipped vocabulary carries several frameworks");

        long projectId = createProject("COVSPREAD");
        long both = createCase(projectId, "COVSPREAD-1");
        long single = createCase(projectId, "COVSPREAD-2");
        linkCase(both, vocabulary.get(0).id());
        linkCase(both, vocabulary.get(1).id());
        linkCase(single, vocabulary.get(0).id());

        ComplianceFrameworkCoverage coverage = coverageService.coverage(projectId);

        assertEquals(2L, coverage.entries().get(0).caseCount());
        assertEquals(1L, coverage.entries().get(1).caseCount());
        assertEquals(2L, coverage.taggedCases(), "a case with two entries counts once in the numerator");
        assertEquals(0L, coverage.untaggedCases());
        assertEquals(1.0, coverage.taggedRate());
    }

    @Test
    void businessTagsAndOtherProjectsStayOut() {
        List<TagInfo> vocabulary = tagService.listCompliance();
        long projectId = createProject("COVSCOPE");
        long otherProjectId = createProject("COVSCOPEOTHER");

        long caseStamped = createCase(projectId, "COVSCOPE-1");
        long businessOnly = createCase(projectId, "COVSCOPE-2");
        long otherCase = createCase(otherProjectId, "COVSCOPE-3");
        linkCase(caseStamped, vocabulary.get(0).id());
        linkCase(businessOnly, businessTag(projectId, "biz-tag-" + projectId));
        linkCase(otherCase, vocabulary.get(0).id());

        ComplianceFrameworkCoverage mine = coverageService.coverage(projectId);
        assertEquals(1L, mine.taggedCases());
        assertEquals(1L, mine.untaggedCases(), "a business tag never counts as a framework tag");
        assertEquals(1L, mine.entries().get(0).caseCount(), "another project's links stay out");

        ComplianceFrameworkCoverage other = coverageService.coverage(otherProjectId);
        assertEquals(1L, other.taggedCases());
        assertEquals(0L, other.untaggedCases());
    }

    @Test
    void emptyProjectReportsZeroWithoutInventingRows() {
        long projectId = createProject("COVEMPTY");

        ComplianceFrameworkCoverage coverage = coverageService.coverage(projectId);

        assertEquals(0L, coverage.taggedCases());
        assertEquals(0L, coverage.untaggedCases());
        assertEquals(0.0, coverage.taggedRate());
        assertFalse(coverage.entries().isEmpty(), "the legend still lists the shipped entries");
        coverage.entries().forEach(entry -> assertEquals(0L, entry.caseCount()));
    }
}
