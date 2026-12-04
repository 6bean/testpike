package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/**
 * Shared fixture lifecycle for document-domain tests that create a throwaway
 * project: creation here, teardown deletes rows in dependency order (chunks ->
 * documents -> membership -> project) so a fixture project never survives its
 * own test. Extracted as the single source because several test classes copied
 * the same create/purge block (R40). Image/asset rows (tp_document_image,
 * tp_document_image_link) ride the FK cascade from tp_document, and their
 * storage objects are intentionally left on disk, keeping the teardown
 * read-only against shared buckets.
 */
final class ScratchProjectCleanup {

    private ScratchProjectCleanup() {
    }

    /** Create a uniquely-named scratch project owned by the local admin user. */
    static long createScratchProject(ProjectService projectService, String labelPrefix) {
        String code = UUID.randomUUID().toString().substring(0, 8);
        return projectService.create(1L,
                new ProjectCreateInput(labelPrefix + code, code, "zh-CN", "P1", null));
    }

    static void deleteProjectCascade(JdbcTemplate jdbcTemplate, Long projectId) {
        if (projectId == null) {
            return;
        }
        jdbcTemplate.update(
                "DELETE FROM tp_document_chunk WHERE document_id IN "
                        + "(SELECT id FROM tp_document WHERE project_id = ?)", projectId);
        jdbcTemplate.update("DELETE FROM tp_document WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_user_project WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
    }
}
