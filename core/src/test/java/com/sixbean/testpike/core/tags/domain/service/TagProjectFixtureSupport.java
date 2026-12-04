package com.sixbean.testpike.core.tags.domain.service;

import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.SharedDbFixtureSweep;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

/**
 * Project scaffolding shared by the tag dictionary tests.
 *
 * <p>Every tag test creates the same tracked plan fixture project and tears the
 * same tree down afterwards; keeping one copy here means a schema or sweep
 * change lands once instead of drifting between test classes.
 */
public final class TagProjectFixtureSupport {

    private static final String PROJECT_CODE_PREFIX = "Project";

    private TagProjectFixtureSupport() {
    }

    /** Creates one fixture project and records it in the caller's teardown ledger. */
    public static long createProject(ProjectService projectService, JdbcTemplate jdbcTemplate,
                                     List<Long> projectIds, String code) {
        return SharedDbFixtureSweep.createPlanFixtureProject(projectService, jdbcTemplate,
                List.of(), PROJECT_CODE_PREFIX, code, projectIds);
    }

    /** Drops the plan fixture tree of every tracked project and resets the ledger. */
    public static void tearDownProjects(JdbcTemplate jdbcTemplate, List<Long> projectIds) {
        SharedDbFixtureSweep.plansTreeDown(jdbcTemplate, List.of(), projectIds);
        projectIds.clear();
    }
}
