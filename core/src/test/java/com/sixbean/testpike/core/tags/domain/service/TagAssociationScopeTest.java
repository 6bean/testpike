package com.sixbean.testpike.core.tags.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cases.api.dto.CaseCreateInput;
import com.sixbean.testpike.core.cases.domain.service.CaseService;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.tags.api.dto.TagCreateInput;
import com.sixbean.testpike.core.tags.api.dto.TagInfo;
import com.sixbean.testpike.core.tags.api.dto.TagLinkInput;
import com.sixbean.testpike.core.tags.api.dto.TagStats;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Read/write scope contract for tag associations.
 * <p>Three surfaces can carry tags: test cases, requirement points and evaluation
 * sets. Each accepts the owning project's business tags plus the shipped
 * compliance framework entries (system bucket, compliance namespace), and each
 * refuses a tag that belongs to another project with a message naming the reason
 * and the place to fix it. Business pickers only read the business namespace, so
 * framework entries never appear in a project tag list or its statistics.
 */
@SpringBootTest(classes = CoreApplication.class)
class TagAssociationScopeTest {

    private static final int NAMESPACE_BUSINESS = 1;
    private static final int NAMESPACE_COMPLIANCE = 2;
    private static final long SYSTEM_BUCKET_PROJECT_ID = 0L;

    @Autowired
    private TagService tagService;

    @Autowired
    private CaseService caseService;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> projectIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (Long projectId : projectIds) {
            jdbcTemplate.update("DELETE FROM tp_requirement_tag WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_judge_evalset_tag WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_requirement WHERE project_id = ?", projectId);
        }
        TagProjectFixtureSupport.tearDownProjects(jdbcTemplate, projectIds);
    }

    private long createProject(String code) {
        return TagProjectFixtureSupport.createProject(projectService, jdbcTemplate, projectIds, code);
    }

    private long createRequirement(long projectId, String title) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO tp_requirement (project_id, title) VALUES (?, ?) RETURNING id
                """, Long.class, projectId, title);
    }

    private long frameworkTagId(String name) {
        return jdbcTemplate.queryForObject("""
                SELECT id FROM tp_tag_dict
                 WHERE project_id = ? AND namespace = ? AND name = ?
                """, Long.class, SYSTEM_BUCKET_PROJECT_ID, NAMESPACE_COMPLIANCE, name);
    }

    @Test
    void businessReadPortsStayInTheBusinessNamespace() {
        long projectId = createProject("TAGSCOPE1");
        String frameworkName = jdbcTemplate.queryForObject("""
                SELECT name FROM tp_tag_dict WHERE namespace = ? ORDER BY id LIMIT 1
                """, String.class, NAMESPACE_COMPLIANCE);
        TagInfo businessTag = tagService.create(1L, new TagCreateInput(projectId, frameworkName, 4));

        List<TagInfo> listed = tagService.list(projectId);
        assertTrue(listed.stream().anyMatch(tag -> tag.id() == businessTag.id()),
                "a project tag may reuse a framework name and still lists");
        assertTrue(listed.stream().allMatch(tag -> tag.projectId() == projectId),
                "the business picker never lists system bucket entries");

        List<TagStats> stats = tagService.stats(projectId);
        assertTrue(stats.stream().anyMatch(row -> row.tagId() == businessTag.id()),
                "statistics cover the project's own tags");
        assertTrue(stats.stream().allMatch(row -> row.caseCount() >= 0),
                "statistics stay readable");

        List<TagInfo> visible = tagService.listVisible(List.of(projectId));
        assertTrue(visible.stream().allMatch(tag -> tag.projectId() == projectId),
                "the visibility batch read stays in business scope");
    }

    @Test
    void complianceReadPortServesTheSystemBucket() {
        List<TagInfo> entries = tagService.listCompliance();
        assertFalse(entries.isEmpty(), "the shipped registry must expose framework entries");
        assertTrue(entries.size() >= 5, "registry ships at least five frameworks, got " + entries.size());
        for (TagInfo entry : entries) {
            assertEquals(SYSTEM_BUCKET_PROJECT_ID, entry.projectId(),
                    "framework entries belong to the system bucket: " + entry.name());
        }
    }

    @Test
    void requirementTagsKeepBusinessAndFrameworkEntries() {
        long projectId = createProject("TAGSCOPE2");
        long requirementId = createRequirement(projectId, "Requirement carrying both namespaces");
        TagInfo businessTag = tagService.create(1L, new TagCreateInput(projectId, "audit-ready", 4));
        long frameworkId = frameworkTagId("SOC 2");

        List<TagInfo> assigned = tagService.setRequirementTags(1L, requirementId,
                new TagLinkInput(projectId, List.of(businessTag.id(), frameworkId)));

        assertEquals(2, assigned.size(), "both the project tag and the framework tag are accepted");
        assertTrue(assigned.stream().anyMatch(tag -> tag.projectId() == SYSTEM_BUCKET_PROJECT_ID),
                "the framework entry keeps its system bucket origin");

        List<TagInfo> readBack = tagService.requirementTags(requirementId);
        assertEquals(2, readBack.size(), "reading back returns exactly the pinned set");
        assertTrue(readBack.stream().anyMatch(tag -> tag.id() == businessTag.id()));
        assertTrue(readBack.stream().anyMatch(tag -> tag.id() == frameworkId));
    }

    @Test
    void requirementTagsRefuseForeignProjectTag() {
        long projectId = createProject("TAGSCOPE3");
        long otherProjectId = createProject("TAGSCOPE4");
        long requirementId = createRequirement(projectId, "Requirement in the first project");
        TagInfo foreign = tagService.create(1L, new TagCreateInput(otherProjectId, "other-project-tag", 4));

        ServiceException refusal = assertThrows(ServiceException.class, () ->
                tagService.setRequirementTags(1L, requirementId,
                        new TagLinkInput(projectId, List.of(foreign.id()))));

        assertEquals("tag.association.foreignTag", refusal.getMessageKey(),
                "refusal names the reason and the fix: " + refusal.getMessage());
    }

    @Test
    void requirementTagsRefuseUnknownRequirementPoint() {
        long projectId = createProject("TAGSCOPE5");
        TagInfo businessTag = tagService.create(1L, new TagCreateInput(projectId, "orphan-check", 4));

        ServiceException refusal = assertThrows(ServiceException.class, () ->
                tagService.setRequirementTags(1L, 987654321L,
                        new TagLinkInput(projectId, List.of(businessTag.id()))));

        assertEquals("tag.association.requirementNotFound", refusal.getMessageKey(),
                "refusal points at the missing requirement: " + refusal.getMessage());
    }

    @Test
    void evaluationSetTagsRoundTripAndResetIdempotently() {
        long projectId = createProject("TAGSCOPE6");
        TagInfo businessTag = tagService.create(1L, new TagCreateInput(projectId, "eval-baseline", 4));
        long frameworkId = frameworkTagId("GDPR");

        tagService.setEvaluationSetTags(1L, "compliance-mini", 3,
                new TagLinkInput(projectId, List.of(businessTag.id(), frameworkId)));
        Integer firstCount = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM tp_judge_evalset_tag
                 WHERE evalset_name = ? AND evalset_version = ? AND project_id = ?
                """, Integer.class, "compliance-mini", 3, projectId);
        assertEquals(2, firstCount, "both entries are pinned");

        // Replaying the same set rewrites nothing: the identity key keeps the
        // row set stable instead of deleting and re-inserting (no timestamp churn).
        tagService.setEvaluationSetTags(1L, "compliance-mini", 3,
                new TagLinkInput(projectId, List.of(businessTag.id(), frameworkId)));
        Integer replayCount = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM tp_judge_evalset_tag
                 WHERE evalset_name = ? AND evalset_version = ? AND project_id = ?
                """, Integer.class, "compliance-mini", 3, projectId);
        assertEquals(firstCount, replayCount, "an identical replay stays at the same row count");

        List<TagInfo> readBack = tagService.evaluationSetTags("compliance-mini", 3, projectId);
        assertEquals(2, readBack.size(), "reading back returns the pinned set");

        tagService.setEvaluationSetTags(1L, "compliance-mini", 3,
                new TagLinkInput(projectId, List.of()));
        assertTrue(tagService.evaluationSetTags("compliance-mini", 3, projectId).isEmpty(),
                "an empty set clears the pins");
    }

    @Test
    void evaluationSetTagsRefuseForeignProjectTag() {
        long projectId = createProject("TAGSCOPE7");
        long otherProjectId = createProject("TAGSCOPE8");
        TagInfo foreign = tagService.create(1L, new TagCreateInput(otherProjectId, "foreign-eval-tag", 4));

        ServiceException refusal = assertThrows(ServiceException.class, () ->
                tagService.setEvaluationSetTags(1L, "cross-project-set", 1,
                        new TagLinkInput(projectId, List.of(foreign.id()))));

        assertEquals("tag.association.foreignTag", refusal.getMessageKey(),
                "refusal names the reason and the fix: " + refusal.getMessage());
    }

    @Test
    void caseTagsAcceptFrameworkEntries() {
        long projectId = createProject("TAGSCOPE9");
        Long caseId = caseService.create(1L, new CaseCreateInput(projectId,
                "Case tagged with a framework entry", "precondition", "expected",
                1, 2, "web", 3, null, 1, null, List.of())).id();
        long frameworkId = frameworkTagId("ISO/IEC 27001");

        List<TagInfo> assigned = tagService.setCaseTags(1L, caseId,
                new TagLinkInput(projectId, List.of(frameworkId)));
        assertEquals(1, assigned.size(), "a case accepts a compliance framework entry");

        Map<Long, List<TagInfo>> batch = tagService.tagsByCases(projectId, List.of(caseId));
        assertEquals(1, batch.get(caseId).size(), "the batch read keeps the framework entry");
        assertEquals(SYSTEM_BUCKET_PROJECT_ID, batch.get(caseId).get(0).projectId(),
                "the framework entry keeps its system bucket origin");
    }
}
