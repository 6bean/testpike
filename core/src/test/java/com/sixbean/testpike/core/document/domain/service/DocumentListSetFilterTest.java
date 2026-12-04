package com.sixbean.testpike.core.document.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.document.api.dto.DocSetInfo;
import com.sixbean.testpike.core.document.api.dto.DocumentInfo;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the document-set filter on the document list read surface: passing a set
 * id narrows the page to rows of that set inside the caller's project, a set id
 * belonging to another project yields an empty page (never a leak), and an
 * absent filter keeps the historical unfiltered shape. Real dev database, no
 * mocks; cleanup deletes only rows created here.
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {
        "testpike.scheduling.enabled=false"})
class DocumentListSetFilterTest {

    @Autowired
    private DocumentService documentService;
    @Autowired
    private DocSetService docSetService;
    @Autowired
    private ProjectService projectService;

    private final List<Long> createdProjectIds = new ArrayList<>();

    private long createProject() {
        String code = UUID.randomUUID().toString().substring(0, 8);
        Long id = projectService.create(1L,
                new ProjectCreateInput("文档集筛选项目" + code, code, "zh-CN", "P1", null));
        createdProjectIds.add(id);
        return id;
    }

    private DocumentInfo upload(long projectId, String filename, Long setId) {
        return documentService.upload(1L, projectId, filename,
                ("# 集筛样例 " + filename + "\n正文内容。").getBytes(StandardCharsets.UTF_8),
                null, setId);
    }

    @AfterEach
    void tearDown() {
        for (Long projectId : createdProjectIds) {
            jdbcTemplateUpdate("DELETE FROM tp_document_image_link WHERE image_id IN "
                    + "(SELECT id FROM tp_document_image WHERE document_id IN "
                    + "(SELECT id FROM tp_document WHERE project_id = ?))", projectId);
            jdbcTemplateUpdate("DELETE FROM tp_document_image WHERE document_id IN "
                    + "(SELECT id FROM tp_document WHERE project_id = ?)", projectId);
            jdbcTemplateUpdate("DELETE FROM tp_document_chunk WHERE document_id IN "
                    + "(SELECT id FROM tp_document WHERE project_id = ?)", projectId);
            jdbcTemplateUpdate("DELETE FROM tp_document WHERE project_id = ?", projectId);
            docSetService.list(projectId, 1, 500).list().forEach(
                    set -> docSetService.delete(set.id()));
        }
    }

    private void jdbcTemplateUpdate(String sql, Object... args) {
        jdbcTemplate.update(sql, args);
    }

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Test
    void setFilterNarrowsPageToSetMembers() {
        long projectId = createProject();
        DocSetInfo set = docSetService.create(projectId, "联合提取集", null);
        DocumentInfo inSet = upload(projectId, "set-member-a.md", set.id());
        upload(projectId, "set-member-b.md", set.id());
        upload(projectId, "standalone.md", null);

        PageResult<DocumentInfo> page =
                documentService.list(projectId, null, null, null, set.id(), 1, 20, null, null);
        assertEquals(2, page.total(), "the set page counts only set members");
        assertEquals(List.of(inSet.id()),
                page.list().stream().filter(d -> d.id().equals(inSet.id()))
                        .map(DocumentInfo::id).toList());
        assertTrue(page.list().stream().allMatch(d -> set.id().equals(d.setId())),
                "every row of a set-filtered page carries the set id");
    }

    @Test
    void foreignSetIdYieldsEmptyPageWithoutLeak() {
        long projectId = createProject();
        long otherProjectId = createProject();
        DocSetInfo foreign = docSetService.create(otherProjectId, "他项目集", null);
        upload(projectId, "own.md", null);

        PageResult<DocumentInfo> page =
                documentService.list(projectId, null, null, null, foreign.id(), 1, 20, null, null);
        assertEquals(0, page.total(), "a set outside the project scope matches nothing here");
        assertTrue(page.list().isEmpty());
    }

    @Test
    void absentFilterKeepsHistoricalUnfilteredShape() {
        long projectId = createProject();
        DocSetInfo set = docSetService.create(projectId, "混合集", null);
        upload(projectId, "mixed-in.md", set.id());
        upload(projectId, "mixed-out.md", null);

        PageResult<DocumentInfo> nullFilter =
                documentService.list(projectId, null, null, null, null, 1, 20, null, null);
        PageResult<DocumentInfo> legacy =
                documentService.list(projectId, null, null, null, 1, 20, null, null);
        assertEquals(nullFilter.total(), legacy.total(),
                "omitting the filter matches the legacy overload row for row");
        assertEquals(2, nullFilter.total());
    }
}
