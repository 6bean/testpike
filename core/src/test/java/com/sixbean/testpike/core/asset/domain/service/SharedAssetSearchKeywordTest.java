package com.sixbean.testpike.core.asset.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.asset.api.dto.AssetPublishRequest;
import com.sixbean.testpike.core.asset.api.dto.SharedAssetInfo;
import com.sixbean.testpike.core.common.clientobject.PageResult;
import com.sixbean.testpike.core.project.api.dto.ProjectCreateInput;
import com.sixbean.testpike.core.project.domain.service.ProjectService;
import com.sixbean.testpike.core.support.AssetFixtureFloors;
import com.sixbean.testpike.core.support.ProjectFixtureRig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keyword search on the discoverable asset list: pickers that need to find one
 * asset among hundreds resolve it server-side instead of preloading one page and
 * filtering in the browser (the single-page preload silently dropped everything
 * past the first page). The filter matches the asset name case-insensitively and
 * treats LIKE wildcards inside the typed keyword as literal characters, so typing
 * "_" or "%" cannot widen the result set.
 * <p>tp_asset carries no factory rows; rows are created above a marked id floor and
 * purged afterwards; projects are created under unique markers and purged by id
 * (R37 — factory tables are never truncated).
 */
@SpringBootTest(classes = CoreApplication.class)
@TestPropertySource(properties = {"testpike.scheduling.enabled=false"})
class SharedAssetSearchKeywordTest {

    @Autowired
    private SharedAssetService assetService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> createdProjectIds = new ArrayList<>();
    private AssetFixtureFloors floors;

    @BeforeEach
    void markFloors() {
        floors = AssetFixtureFloors.mark(jdbcTemplate);
    }

    @AfterEach
    void sweepRows() {
        floors.sweep(jdbcTemplate);
        ProjectFixtureRig.purgeViaService(projectService, 1L, createdProjectIds);
    }

    private long createProject(String tag) {
        String code = "kw" + UUID.randomUUID().toString().substring(0, 8);
        long id = projectService.create(1L,
                new ProjectCreateInput("SharedAssetSearch " + tag + " " + code, code,
                        "zh-CN", "P1", null));
        createdProjectIds.add(id);
        return id;
    }

    private void publish(long ownerProjectId, String name) {
        assetService.publish(1L, ownerProjectId,
                new AssetPublishRequest(ownerProjectId, "gen_function", name, "{\"content\":\"x\"}"));
    }

    @Test
    void keywordNarrowsByNameIgnoringCase() {
        long projectId = createProject("CaseFold");
        String marker = UUID.randomUUID().toString().substring(0, 8);
        publish(projectId, "Checkout Alpha " + marker);
        publish(projectId, "Checkout Beta " + marker);

        PageResult<SharedAssetInfo> page = assetService.listDiscoverable(
                null, "alpha " + marker, 1, 50, null, null);

        assertEquals(1, page.list().size());
        assertEquals("Checkout Alpha " + marker, page.list().get(0).name());
        assertEquals(1, page.total());
    }

    @Test
    void blankKeywordKeepsFullList() {
        long projectId = createProject("Blank");
        String marker = UUID.randomUUID().toString().substring(0, 8);
        publish(projectId, "Blank One " + marker);
        publish(projectId, "Blank Two " + marker);

        PageResult<SharedAssetInfo> page = assetService.listDiscoverable(
                null, "   ", 1, 50, null, null);

        long mine = page.list().stream()
                .filter(row -> row.name().contains(marker))
                .count();
        assertEquals(2, mine);
    }

    @Test
    void wildcardCharactersInKeywordAreLiteral() {
        long projectId = createProject("Wildcard");
        String marker = UUID.randomUUID().toString().substring(0, 8);
        publish(projectId, "Under_x " + marker);
        publish(projectId, "UnderAx " + marker);

        PageResult<SharedAssetInfo> page = assetService.listDiscoverable(
                null, "Under_x " + marker, 1, 50, null, null);

        assertEquals(1, page.list().size());
        assertEquals("Under_x " + marker, page.list().get(0).name());
    }

    @Test
    void keywordComposesWithKindFilter() {
        long projectId = createProject("KindCompose");
        String marker = UUID.randomUUID().toString().substring(0, 8);
        publish(projectId, "Compose Gen " + marker);
        assetService.publish(1L, projectId,
                new AssetPublishRequest(projectId, "login_recipe",
                        "Compose Recipe " + marker, "{\"steps\":[]}"));

        PageResult<SharedAssetInfo> typed = assetService.listDiscoverable(
                "login_recipe", "compose", 1, 50, null, null);

        assertTrue(typed.list().stream().allMatch(row -> "login_recipe".equals(row.kind())));
        assertTrue(typed.list().stream().anyMatch(row -> row.name().contains(marker)));
    }
}
