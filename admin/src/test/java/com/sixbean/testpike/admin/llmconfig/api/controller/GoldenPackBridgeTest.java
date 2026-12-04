package com.sixbean.testpike.admin.llmconfig.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.llmconfig.api.dto.GoldenPackBuildInput;
import com.sixbean.testpike.admin.llmconfig.api.dto.GoldenPackPageView;
import com.sixbean.testpike.admin.llmconfig.api.dto.GoldenPackSummary;
import com.sixbean.testpike.admin.llmconfig.infrastructure.remote.client.StubLlmConfigClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Admin bridge contract test for the golden annotation pack surface.
 * Same rule family as LlmConfigRouteReplayBridgeTest:
 * (1) every parameter reaches the core client untouched — a dropped filter
 * silently shows another project's pack or a stale version;
 * (2) the core answer passes back exactly — a dropped field silently empties
 * a page column;
 * (3) JSON component names mirror the core internal contract one-to-one,
 * because the cross-service bridge matches by name.
 * StubLlmConfigClient is the stand-in here; the real admin-to-core hop is
 * covered by the L3 probe at segment close.
 */
class GoldenPackBridgeTest {

    private final StubLlmConfigClient client = new StubLlmConfigClient();
    private final LlmConfigController controller = new LlmConfigController(client, null);
    // the pack summary carries a build timestamp, so the mapper needs the JSR-310
    // module the running services already register (plain ObjectMapper refuses it)
    private final ObjectMapper mapper = new ObjectMapper()
            .findAndRegisterModules()
            .configure(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, true);

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void loginAdmin() {
        UserContext.set(new CurrentUser(1L, "admin", "A", "系统管理员", List.of("ADMIN"),
                System.currentTimeMillis() + 3600_000, null));
    }

    private static GoldenPackSummary summary(long id, String packName, int version) {
        return new GoldenPackSummary(id, 7L, packName, version,
                "a".repeat(64), 12, 30, 4, "nightly pin", LocalDateTime.of(2026, 11, 27, 21, 0));
    }

    @Test
    void buildPackForwardsTheWholeBodyAndReturnsTheCoreSummary() {
        loginAdmin();
        GoldenPackSummary pinned = summary(41L, "回归演示金样", 3);
        client.returnedPack(pinned);
        GoldenPackSummary answer = controller.buildPack(new GoldenPackBuildInput(7L, "回归演示金样", "nightly pin"))
                .getData();
        assertSame(pinned, answer,
                "the pinned summary must pass through untouched — counts and digest belong to core");
        assertEquals(7L, client.lastPackBuildProjectId());
        assertEquals("回归演示金样", client.lastPackBuildName());
        assertEquals("nightly pin", client.lastPackBuildNote(),
                "a dropped note silently loses the operator's build reason");
    }

    @Test
    void latestPackForwardsProjectAndNameAndAllowsAnAbsentPack() {
        loginAdmin();
        client.returnedPack(null);
        assertEquals(null, controller.latestPack(9L, "从未固化的包").getData(),
                "never-built reads as an empty answer, not an error");
        assertEquals(9L, client.lastPackLatestProjectId());
        assertEquals("从未固化的包", client.lastPackLatestName());
    }

    @Test
    void packsPageForwardsEveryFilterAndWindowVerbatim() {
        loginAdmin();
        GoldenPackPageView page = new GoldenPackPageView(List.of(summary(41L, "回归演示金样", 2)), 5L, 2, 20);
        client.returnedPackPage(page);
        assertSame(page, controller.packs(7L, "回归演示金样", 2, 20).getData(),
                "ledger rows must pass through untouched — a dropped field empties a column");
        assertEquals(7L, client.lastPacksProjectId());
        assertEquals("回归演示金样", client.lastPacksName());
        assertEquals(2, client.lastPacksPage());
        assertEquals(20, client.lastPacksPageSize(),
                "the window must reach core verbatim (the clamp lives in the ledger)");
    }

    @Test
    void absentPackNameReachesTheClientAsNull() {
        loginAdmin();
        controller.packs(7L, null, 1, 50);
        assertEquals(null, client.lastPacksName(),
                "an omitted name filter means the whole project listing, not a literal filter");
    }

    @Test
    void summaryJsonFieldNamesAlignWithCoreContract() throws Exception {
        Map<?, ?> row = mapper.readValue(mapper.writeValueAsString(summary(1L, "p", 1)), Map.class);
        assertEquals(List.of("id", "projectId", "packName", "packVersion", "snapshotDigest",
                        "requirementTotal", "caseTotal", "materialDocumentTotal", "note", "createdAt"),
                row.keySet().stream().toList(),
                "admin mirror must carry every core GoldenPackSummary component — the pack page "
                        + "renders version, digest and the three totals straight from these");
    }

    @Test
    void pageViewJsonFieldNamesAlignWithCoreContract() throws Exception {
        Map<?, ?> page = mapper.readValue(mapper.writeValueAsString(
                new GoldenPackPageView(List.of(), 0L, 1, 50)), Map.class);
        assertEquals(List.of("rows", "total", "page", "pageSize"), page.keySet().stream().toList(),
                "admin mirror must carry core GoldenPackPageView component names exactly");
    }
}
