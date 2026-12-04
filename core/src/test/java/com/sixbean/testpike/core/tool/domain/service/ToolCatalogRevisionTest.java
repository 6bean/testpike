package com.sixbean.testpike.core.tool.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.ToolSuiteSupport;
import com.sixbean.testpike.core.tool.api.dto.ProjectToolBindingInput;
import com.sixbean.testpike.core.tool.api.dto.ProjectToolBindingItem;
import com.sixbean.testpike.core.tool.api.dto.ToolCreateInput;
import com.sixbean.testpike.core.tool.api.dto.ToolFcAssemblyItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Catalog revision stamped on an assembly read: one value per read, moving with
 * the catalog so a reader holding the rows knows when to drop them.
 */
@SpringBootTest(classes = CoreApplication.class)
class ToolCatalogRevisionTest {

    @Autowired
    private ToolFcAssemblyService toolFcAssemblyService;

    @Autowired
    private ToolService toolService;

    @Autowired
    private ProjectToolService projectToolService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private ToolSuiteSupport support;

    @BeforeEach
    void openSuite() {
        support = ToolSuiteSupport.beginSuite(jdbcTemplate, List.of("tp_user_project"));
    }

    @AfterEach
    void closeSuite() {
        support.sweep();
    }

    @Test
    void oneReadSharesOneRevisionThatMovesWhenTheCatalogChanges() {
        long projectId = support.createProject("catalogrev");
        long toolId = publishHttpTool(projectId, "rev-tool");
        bind(projectId, List.of(toolId));

        List<ToolFcAssemblyItem> first = toolFcAssemblyService.getAssemblyItems(projectId);
        String revision = revisionOf(first, toolId);
        assertNotNull(revision);
        assertTrue(revision.matches("\\d+:\\d+"),
                "revision shape is count:max-updated-at-millis, was " + revision);
        assertEquals(1, first.stream().map(ToolFcAssemblyItem::catalogRevision).distinct().count(),
                "every row of one read carries the same revision");

        jdbcTemplate.update(
                "UPDATE tp_tool SET updated_at = now() + interval '2 seconds' WHERE id = ?", toolId);
        String moved = revisionOf(toolFcAssemblyService.getAssemblyItems(projectId), toolId);
        assertNotEquals(revision, moved, "an edited row moves the revision so a cache revalidates");

        long secondToolId = publishHttpTool(projectId, "rev-tool-2");
        bind(projectId, List.of(toolId, secondToolId));
        String grown = revisionOf(toolFcAssemblyService.getAssemblyItems(projectId), toolId);
        assertEquals(count(moved) + 1, count(grown), "a new candidate raises the count half");
    }

    private long publishHttpTool(long projectId, String name) {
        return support.createPublishedTool(toolService, 1L, new ToolCreateInput(projectId, name,
                2, "data", null, null, null, "{\"type\":\"object\"}", null, 1,
                "{\"url\":\"http://127.0.0.1:9/echo\"}", 30000, null)).id();
    }

    /**
     * A project-private tool reaches assembly only through an enabled binding
     * row, and the save replaces the whole set — pass every tool that must stay
     * visible in this one call (system-level rows pass through by default).
     */
    private void bind(long projectId, List<Long> toolIds) {
        List<ProjectToolBindingItem> items = toolIds.stream()
                .map(id -> new ProjectToolBindingItem(id, 1))
                .toList();
        projectToolService.saveBindings(1L, projectId, new ProjectToolBindingInput(items, null));
    }

    private String revisionOf(List<ToolFcAssemblyItem> items, long toolId) {
        return items.stream().filter(i -> i.toolId() == toolId).findFirst()
                .orElseThrow().catalogRevision();
    }

    private long count(String revision) {
        return Long.parseLong(revision.split(":")[0]);
    }
}
