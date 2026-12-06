package com.sixbean.testpike.core.llmconfig.domain.service;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.llmconfig.api.dto.ProjectLlmConfigInfo;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.LlmConfigSharedDbFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ticket-binding integrity (dangling-reference exposure): a project row whose
 * llm_config_id points at a deleted (or never-existing) config row must not
 * read back as a silent null name. The read projection carries an explicit
 * configRowMissing flag so every consumer (admin bridge, UI, dialog tools)
 * can state "this row is gone" instead of guessing; the bind write path
 * keeps refusing unknown ids (pinned here) and historical dangling rows are
 * surfaced only through the offline ledger, never silently cleared.
 */
@SpringBootTest(classes = CoreApplication.class)
class ProjectModelBindingIntegrityTest {

    /** Fixture marker for project codes owned by this test class (prefix). */
    private static final String MARKER = "BINDGAP";

    /**
     * Per-run unique tag: fixture codes are MARKER + tag + 2-char scenario
     * token (kept under the 20-char project-code cap), so residue from an
     * aborted run can never collide with this run's rows, while the
     * class-owned prefix still lets every sweep clean only this class's own
     * namespace (§10c).
     */
    private static final String RUN_TAG =
            java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 6);

    /** Config id guaranteed absent from tp_llm_config (well above max id). */
    private static final long GHOST_CONFIG_ID = 999_999_901L;

    @Autowired
    private LlmConfigService llmConfigService;

    @Autowired
    private ProjectService projectService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanFixtureRows() {
        // R37: never TRUNCATE factory tables — sweep only this class's code
        // prefix (BINDGAP%), which also self-heals residue from aborted runs.
        LlmConfigSharedDbFixture.cleanPreservingFactoryByCodePrefix(jdbcTemplate, List.of(MARKER));
    }

    private long createProject(String scenario, String codeTag) {
        return projectService.create(5L, new ProjectCreateInput(
                "binding-integrity-" + scenario,
                MARKER + RUN_TAG + codeTag, "zh-CN", "P1", null));
    }

    @Test
    void danglingBindingReadsBackWithMissingRowFlag() {
        long projectId = createProject("dangling", "dg");
        // Simulate the bypass write path the incident came from: raw SQL sets
        // a binding that no longer (or never) matches a tp_llm_config row.
        jdbcTemplate.update("UPDATE tp_project SET llm_config_id = ? WHERE id = ?",
                GHOST_CONFIG_ID, projectId);

        ProjectLlmConfigInfo view = llmConfigService.getProjectConfig(projectId);

        assertNotNull(view);
        assertEquals(GHOST_CONFIG_ID, view.llmConfigId());
        assertTrue(view.configRowMissing(),
                "read projection must flag a binding whose config row is absent");
    }

    @Test
    void cleanBindingReadsWithoutMissingRowFlag() {
        long projectId = createProject("clean", "cl");
        // §10c-2 fixture self-supply: bind against a row THIS test owns. The
        // previous guard counted factory embedding rows (model_type=2 anchor
        // in LlmConfigSharedDbFixture) but then picked an id from
        // model_type=1, which only exists after the install seeding channel
        // runs (slot-default-* names, absent from schema-init) — on a clean
        // CI database queryForObject threw EmptyResult before any assert.
        String cfgName = MARKER + RUN_TAG + "cf";
        jdbcTemplate.update("INSERT INTO tp_llm_config (name, provider, model_name, "
                        + "base_url, model_type, status, is_default, description) "
                        + "VALUES (?, 'openai', 'bindgap-clean', "
                        + "'http://127.0.0.1:1/unused', 1, 1, 0, 'binding integrity fixture')",
                cfgName);
        Long configId = jdbcTemplate.queryForObject(
                "SELECT id FROM tp_llm_config WHERE name = ?", Long.class, cfgName);
        assertNotNull(configId);
        try {
            jdbcTemplate.update("UPDATE tp_project SET llm_config_id = ? WHERE id = ?",
                    configId, projectId);

            ProjectLlmConfigInfo view = llmConfigService.getProjectConfig(projectId);

            assertNotNull(view);
            assertEquals(configId, view.llmConfigId());
            assertFalse(view.configRowMissing(),
                    "a binding that resolves must not carry the missing-row flag");
            assertNotNull(view.llmConfigName());
        } finally {
            // Own-id delete only (R37: factory rows untouched); the prefix
            // sweep in @BeforeEach/@AfterEach is the aborted-run backstop.
            jdbcTemplate.update("DELETE FROM tp_llm_config WHERE id = ?", configId);
        }
    }

    @Test
    void bindWriteStillRejectsUnknownConfigIdNamingIt() {
        long projectId = createProject("writewall", "ww");

        ServiceException refusal = assertThrows(ServiceException.class,
                () -> llmConfigService.updateProjectConfig(5L, projectId, GHOST_CONFIG_ID));

        assertEquals(BizErrorCode.NOT_FOUND, refusal.getCode());
        assertTrue(refusal.getMessage().contains(String.valueOf(GHOST_CONFIG_ID)),
                "refusal must name the offending id so the operator can find the row");
        // The rejected attempt must not have persisted anything.
        ProjectLlmConfigInfo after = llmConfigService.getProjectConfig(projectId);
        assertNotNull(after);
        assertEquals(null, after.llmConfigId());
    }

    @Test
    void unboundBindingReadsCleanWithoutFlag() {
        long projectId = createProject("unbound", "ub");

        ProjectLlmConfigInfo view = llmConfigService.getProjectConfig(projectId);

        assertNotNull(view);
        assertEquals(null, view.llmConfigId());
        assertFalse(view.configRowMissing(),
                "no binding at all is not a dangling reference");
    }
}
