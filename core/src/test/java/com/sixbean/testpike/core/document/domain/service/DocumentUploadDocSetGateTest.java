package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocSetInfo;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the single upload gate every doc.upload facade shares: passing a set id
 * at upload time must validate against the set (exists + same project) before
 * any row is booked, a refused call writes nothing, and uploads without a set
 * are booked into the lazily created project default set (the gate never lets
 * a document land outside all attribution). The gate verdict
 * itself lives in DocSetService.requireSetForUpload (one source); these tests
 * pin that DocumentService actually consumes it instead of re-checking.
 * <p>Real dev database, no mocks. Cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class DocumentUploadDocSetGateTest {

    @Autowired
    private DocumentService documentService;
    @Autowired
    private DocSetService docSetService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> createdProjectIds = new ArrayList<>();
    private final List<Long> createdSetIds = new ArrayList<>();

    private long createProject() {
        String code = UUID.randomUUID().toString().substring(0, 8);
        Long id = projectService.create(1L,
                new ProjectCreateInput("文档集门项目" + code, code, "zh-CN", "P1", null));
        createdProjectIds.add(id);
        return id;
    }

    private DocSetInfo createSet(long projectId, String name) {
        DocSetInfo set = docSetService.create(projectId, name, null);
        createdSetIds.add(set.id());
        return set;
    }

    private DocumentInfo upload(long projectId, String filename, Long setId) {
        return documentService.upload(1L, projectId, filename,
                ("# 门样例 " + filename + "\n正文内容。").getBytes(StandardCharsets.UTF_8),
                null, setId);
    }

    private Map<String, Object> row(long documentId) {
        return jdbcTemplate.queryForMap(
                "SELECT set_id, doc_category, status FROM tp_document WHERE id = ?", documentId);
    }

    @AfterEach
    void tearDown() {
        for (long projectId : createdProjectIds) {
            jdbcTemplate.update("DELETE FROM tp_document WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_user_project WHERE project_id = ?", projectId);
            jdbcTemplate.update("DELETE FROM tp_project WHERE id = ?", projectId);
        }
        createdProjectIds.clear();
        if (!createdSetIds.isEmpty()) {
            jdbcTemplate.update("DELETE FROM tp_doc_set WHERE id = ANY(?)",
                    (Object) createdSetIds.toArray(Long[]::new));
            createdSetIds.clear();
        }
    }

    @Test
    void uploadIntoOwnedSetBooksSetIdOnRowAndResult() {
        long projectId = createProject();
        DocSetInfo set = createSet(projectId, "联合提取集");
        DocumentInfo doc = upload(projectId, "grouped.md", set.id());
        assertEquals(set.id(), doc.setId());
        assertEquals(set.id(), ((Number) row(doc.id()).get("set_id")).longValue());
    }

    @Test
    void uploadWithForeignProjectSetIsRefusedNamingBothSidesAndWritesNothing() {
        long projectA = createProject();
        long projectB = createProject();
        DocSetInfo setInB = createSet(projectB, "别项目文档集");
        Long before = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document WHERE project_id = ?", Long.class, projectA);
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> upload(projectA, "refused.md", setInB.id()));
        assertTrue(refusal.getMessage().contains("#" + setInB.id()),
                "refusal must name the set id, was: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("#" + projectA)
                        && refusal.getMessage().contains("#" + projectB),
                "refusal must name both projects, was: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("文档管理"),
                "refusal must point at the user entry, was: " + refusal.getMessage());
        Long after = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_document WHERE project_id = ?", Long.class, projectA);
        assertEquals(before, after, "a refused upload must leave no document row");
    }

    @Test
    void uploadWithUnknownSetIsRefusedWithEntryPathNotLegacyGuidance() {
        long projectId = createProject();
        ServiceException refusal = assertThrows(ServiceException.class,
                () -> upload(projectId, "ghost.md", 999_999_999L));
        assertTrue(refusal.getMessage().contains("不存在"),
                "refusal must say the set is missing, was: " + refusal.getMessage());
        assertTrue(refusal.getMessage().contains("文档管理"),
                "refusal must point at the user entry, was: " + refusal.getMessage());
    }

    @Test
    void uploadWithoutSetBooksTheLazilyCreatedProjectDefaultSet() {
        long projectId = createProject();
        DocumentInfo doc = documentService.upload(1L, projectId, "legacy.md",
                "# 独立文档\n正文内容。".getBytes(StandardCharsets.UTF_8), null);
        assertNotNull(doc.id());
        assertNotNull(doc.setId(),
                "the single upload gate routes set-less uploads into the project default set");
        assertEquals(doc.setId(), row(doc.id()).get("set_id"),
                "the booked row must carry the same default-set key as the result");
        Long defaultRows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM tp_doc_set WHERE project_id = ? AND is_default",
                Long.class, projectId);
        assertEquals(1L, defaultRows, "exactly one default set row is created per project");
        createdSetIds.add(doc.setId());
    }
}
