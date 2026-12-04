package com.sixbean.testpike.core.tags.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.tags.domain.component.ComplianceFrameworkTagInitializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Namespace isolation contract for tag dictionaries.
 * <p>The tag dictionary splits into two namespaces: project business tags and
 * compliance framework tags. Framework entries are shipped by the registry
 * resource (adding an entry never needs a code change) and live in the system
 * bucket (project_id = 0) so every project sees them without per-project setup,
 * while business pickers only ever read their own namespace.
 * <p>Requirement points and evaluation sets gain their own tag association
 * tables because neither is a test case: the existing case/skill join tables
 * cannot carry their links, and evaluation sets are keyed by (name, version)
 * with no entity row of their own.
 */
@SpringBootTest(classes = CoreApplication.class)
class ComplianceFrameworkTagNamespaceTest {

    private static final int NAMESPACE_BUSINESS = 1;
    private static final int NAMESPACE_COMPLIANCE = 2;
    private static final long SYSTEM_BUCKET_PROJECT_ID = 0L;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private ComplianceFrameworkTagInitializer frameworkTagInitializer;

    private final List<Long> projectIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (Long projectId : projectIds) {
            jdbcTemplate.update("""
                    DELETE FROM tp_requirement_tag
                     WHERE requirement_id IN (SELECT id FROM tp_requirement WHERE project_id = ?)
                    """, projectId);
            jdbcTemplate.update("DELETE FROM tp_judge_evalset_tag WHERE project_id = ?", projectId);
        }
        TagProjectFixtureSupport.tearDownProjects(jdbcTemplate, projectIds);
    }

    private long createProject(String code) {
        return TagProjectFixtureSupport.createProject(projectService, jdbcTemplate, projectIds, code);
    }

    @Test
    void frameworkEntriesLandInSystemBucketWithComplianceNamespace() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT project_id, namespace, name
                  FROM tp_tag_dict
                 WHERE namespace = ?
                """, NAMESPACE_COMPLIANCE);

        assertTrue(rows.size() >= 5,
                "registry must ship at least five compliance framework entries, got " + rows.size());
        for (Map<String, Object> row : rows) {
            assertEquals(SYSTEM_BUCKET_PROJECT_ID,
                    ((Number) row.get("project_id")).longValue(),
                    "compliance entries belong to the system bucket");
            assertNotNull(row.get("name"));
        }
    }

    @Test
    void reRunningTheRegistryInsertKeepsTheEntryCountStable() {
        Integer before = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_tag_dict WHERE namespace = ?", Integer.class, NAMESPACE_COMPLIANCE);

        frameworkTagInitializer.run(null);
        frameworkTagInitializer.run(null);

        Integer after = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_tag_dict WHERE namespace = ?", Integer.class, NAMESPACE_COMPLIANCE);
        assertEquals(before, after, "re-seeding only inserts missing entries");
    }

    @Test
    void businessNamespaceIsIndependentFromComplianceFrameworkNames() {
        long projectId = createProject("TAGNS");
        String frameworkName = jdbcTemplate.queryForObject("""
                SELECT name FROM tp_tag_dict WHERE namespace = ? ORDER BY name LIMIT 1
                """, String.class, NAMESPACE_COMPLIANCE);

        jdbcTemplate.update("""
                INSERT INTO tp_tag_dict (project_id, name, type, namespace)
                VALUES (?, ?, 4, ?)
                """, projectId, frameworkName, NAMESPACE_BUSINESS);

        Integer businessHits = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM tp_tag_dict WHERE project_id = ? AND namespace = ? AND name = ?
                """, Integer.class, projectId, NAMESPACE_BUSINESS, frameworkName);
        Integer complianceHits = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM tp_tag_dict WHERE project_id = ? AND namespace = ? AND name = ?
                """, Integer.class, SYSTEM_BUCKET_PROJECT_ID, NAMESPACE_COMPLIANCE, frameworkName);

        assertEquals(1, businessHits, "a project may own a business tag with a framework-like name");
        assertEquals(1, complianceHits, "the framework entry stays in the system bucket");

        Integer visibleToBusinessPicker = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM tp_tag_dict
                 WHERE (project_id = ? OR project_id = 0) AND namespace = ?
                """, Integer.class, projectId, NAMESPACE_BUSINESS);
        assertEquals(1, visibleToBusinessPicker,
                "business pickers never read the compliance namespace");
    }

    @Test
    void duplicateComplianceNameInSystemBucketIsRejected() {
        String frameworkName = jdbcTemplate.queryForObject("""
                SELECT name FROM tp_tag_dict WHERE namespace = ? ORDER BY name LIMIT 1
                """, String.class, NAMESPACE_COMPLIANCE);

        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> jdbcTemplate.update("""
                INSERT INTO tp_tag_dict (project_id, name, type, namespace)
                VALUES (0, ?, 4, ?)
                """, frameworkName, NAMESPACE_COMPLIANCE));
    }

    @Test
    void requirementTagsCarryProjectScopeAndRejectDuplicates() {
        long projectId = createProject("TAGREQ");
        Long requirementId = jdbcTemplate.queryForObject("""
                INSERT INTO tp_requirement (project_id, source, title, status)
                VALUES (?, 3, 'tagged requirement', 1) RETURNING id
                """, Long.class, projectId);
        String frameworkName = jdbcTemplate.queryForObject("""
                SELECT name FROM tp_tag_dict WHERE namespace = ? ORDER BY name LIMIT 1
                """, String.class, NAMESPACE_COMPLIANCE);
        Long tagId = jdbcTemplate.queryForObject("""
                SELECT id FROM tp_tag_dict WHERE project_id = 0 AND namespace = ? AND name = ?
                """, Long.class, NAMESPACE_COMPLIANCE, frameworkName);

        jdbcTemplate.update("""
                INSERT INTO tp_requirement_tag (requirement_id, tag_id, project_id)
                VALUES (?, ?, ?)
                """, requirementId, tagId, projectId);

        Long pinnedProject = jdbcTemplate.queryForObject("""
                SELECT project_id FROM tp_requirement_tag WHERE requirement_id = ? AND tag_id = ?
                """, Long.class, requirementId, tagId);
        assertEquals(projectId, pinnedProject);

        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> jdbcTemplate.update("""
                INSERT INTO tp_requirement_tag (requirement_id, tag_id, project_id)
                VALUES (?, ?, ?)
                """, requirementId, tagId, projectId));

        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbcTemplate.update("""
                INSERT INTO tp_requirement_tag (requirement_id, tag_id) VALUES (?, ?)
                """, requirementId, tagId));
    }

    @Test
    void evalSetTagsKeyOnSetNameAndVersion() {
        long projectId = createProject("TAGSET");
        String frameworkName = jdbcTemplate.queryForObject("""
                SELECT name FROM tp_tag_dict WHERE namespace = ? ORDER BY name LIMIT 1
                """, String.class, NAMESPACE_COMPLIANCE);
        Long tagId = jdbcTemplate.queryForObject("""
                SELECT id FROM tp_tag_dict WHERE project_id = 0 AND namespace = ? AND name = ?
                """, Long.class, NAMESPACE_COMPLIANCE, frameworkName);

        jdbcTemplate.update("""
                INSERT INTO tp_judge_evalset_tag (evalset_name, evalset_version, tag_id, project_id)
                VALUES ('suite-a', 1, ?, ?)
                """, tagId, projectId);
        jdbcTemplate.update("""
                INSERT INTO tp_judge_evalset_tag (evalset_name, evalset_version, tag_id, project_id)
                VALUES ('suite-a', 2, ?, ?)
                """, tagId, projectId);

        Integer pinned = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM tp_judge_evalset_tag WHERE evalset_name = 'suite-a' AND project_id = ?
                """, Integer.class, projectId);
        assertEquals(2, pinned, "each evaluation set version carries its own tag row");

        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> jdbcTemplate.update("""
                INSERT INTO tp_judge_evalset_tag (evalset_name, evalset_version, tag_id, project_id)
                VALUES ('suite-a', 1, ?, ?)
                """, tagId, projectId));
    }
}
