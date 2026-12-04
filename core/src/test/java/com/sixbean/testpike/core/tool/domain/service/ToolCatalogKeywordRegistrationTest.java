package com.sixbean.testpike.core.tool.domain.service;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.support.ToolSuiteSupport;
import com.sixbean.testpike.core.tool.api.dto.ToolCreateInput;
import com.sixbean.testpike.core.tool.api.dto.ToolFcAssemblyItem;
import com.sixbean.testpike.core.tool.api.dto.ToolInfo;
import com.sixbean.testpike.core.tool.api.dto.ToolUpdateInput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Retrieval keyword registration on the tool catalog: what the owner saves is
 * exactly what the catalog search reads back, through every write path
 * (create, draft edit, published metadata edit, published content edit) and
 * through the assembly shape the assistant consumes.
 *
 * <p>Fixture discipline: creations are tracked by {@link ToolSuiteSupport} and
 * every assertion reads a fixture-scoped row, so shipped factory tools never
 * bias a count.
 */
@SpringBootTest(classes = CoreApplication.class)
class ToolCatalogKeywordRegistrationTest {

    @Autowired
    private ToolService toolService;

    @Autowired
    private ToolFcAssemblyService toolFcAssemblyService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private ToolSuiteSupport support;

    @BeforeEach
    void openKeywordSuite() {
        support = ToolSuiteSupport.beginSuite(jdbcTemplate, List.of("tp_user_project"));
    }

    @AfterEach
    void clearKeywordSuite() {
        support.sweep();
    }

    /** PostgreSQL renders jsonb text with a space after each comma; compare compact. */
    private String compact(String keywordsJson) {
        return keywordsJson == null ? null : keywordsJson.replace(", ", ",");
    }

    private ToolCreateInput docTool(String name, String description, String keywordsJson) {
        return new ToolCreateInput(null, name, 1, "data", description, "body text",
                null, null, null, null, null, null, null, keywordsJson);
    }

    @Test
    void createStoresNormalizedKeywordList() {
        ToolInfo created = support.createPublishedTool(toolService, 1L,
                docTool("reconcile export", "reconciliation helper",
                        "[\" reconcile \",\"receipt\",\"reconcile\"]"));

        assertEquals("[\"reconcile\",\"receipt\"]", compact(toolService.get(created.id()).keywordsJson()));
    }

    @Test
    void createWithoutKeywordsKeepsEmptyArray() {
        ToolInfo created = support.createPublishedTool(toolService, 1L,
                docTool("plain export", "no keywords yet", null));

        assertEquals("[]", compact(toolService.get(created.id()).keywordsJson()));
    }

    @Test
    void publishedMetadataEditPersistsKeywords() {
        ToolInfo created = support.createPublishedTool(toolService, 1L,
                docTool("metadata export", "metadata edit path", "[\"alpha\"]"));

        toolService.update(1L, created.id(), new ToolUpdateInput(created.version(), null,
                "data", null, null, null, null, null, null, null, null,
                "[\"beta\",\"gamma\"]"));

        assertEquals("[\"beta\",\"gamma\"]", compact(toolService.get(created.id()).keywordsJson()));
    }

    @Test
    void publishedContentEditKeepsKeywordsThroughReapproval() {
        ToolInfo created = support.createPublishedTool(toolService, 1L,
                docTool("content export", "content edit path", "[\"alpha\"]"));

        ToolInfo edited = toolService.update(1L, created.id(),
                new ToolUpdateInput(created.version(), null, "data", null, "new body text",
                        null, null, null, null, null, null, "[\"delta\"]"));

        assertEquals("[\"delta\"]", compact(toolService.get(edited.id()).keywordsJson()));
    }

    @Test
    void draftEditPersistsKeywords() {
        String draftName = "draft export " + System.nanoTime();
        ToolInfo draft = toolService.create(1L, docTool(draftName, "draft edit path", null));

        toolService.update(1L, draft.id(), new ToolUpdateInput(draft.version(), null, null,
                null, null, null, null, null, null, null, null, "[\"epsilon\"]"));

        assertEquals("[\"epsilon\"]", compact(toolService.get(draft.id()).keywordsJson()));
    }

    @Test
    void assemblyCarriesDescriptionAndKeywords() {
        long projectId = support.createProject("kwasm");
        support.createPublishedTool(toolService, 1L,
                docTool("assembly export", "assembly description", "[\"zeta\"]"));

        List<ToolFcAssemblyItem> items = toolFcAssemblyService.getAssemblyItems(projectId);
        ToolFcAssemblyItem item = items.stream()
                .filter(i -> i.name() != null && i.name().startsWith("assembly export"))
                .findFirst()
                .orElse(null);

        assertNotNull(item);
        assertEquals("assembly description", item.description());
        assertEquals("[\"zeta\"]", compact(item.keywordsJson()));
    }

    @Test
    void nonArrayKeywordsAreRejected() {
        assertThrows(ServiceException.class, () -> toolService.create(1L,
                docTool("bad keywords", "object instead of array", "{\"alpha\":1}")));
    }

    @Test
    void overlongKeywordListIsRejected() {
        StringBuilder tooMany = new StringBuilder("[");
        for (int i = 0; i < 21; i++) {
            if (i > 0) {
                tooMany.append(',');
            }
            tooMany.append('"').append("term").append(i).append('"');
        }
        tooMany.append(']');
        String payload = tooMany.toString();

        ServiceException error = assertThrows(ServiceException.class,
                () -> toolService.create(1L, docTool("too many words", "cap check", payload)));
        assertTrue(error.getMessage().contains("limit 20"));
    }
}
