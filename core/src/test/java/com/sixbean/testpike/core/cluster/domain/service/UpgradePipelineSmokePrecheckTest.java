package com.sixbean.testpike.core.cluster.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cluster.api.dto.ReleaseRegisterInput;
import com.sixbean.testpike.core.cluster.api.dto.UpgradePlanCreateInput;
import com.sixbean.testpike.core.cluster.api.dto.UpgradePlanInfo;
import com.sixbean.testpike.core.cluster.domain.component.WavePlanGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Swap-time smoke precheck on the platform wave path: a wave is dispatched
 * only when the ledger holds BOTH a version anchor (current version of the
 * node x family row, the rollback authority) AND a live health anchor (the
 * row reported inside the freshness window). Either one missing = fail-closed
 * brake with zero commands queued, because swapping without a rollback
 * baseline cannot be undone.
 * <p>No mocks: the real dev database carries ledger, manifest, token, plan
 * and the command queue end to end.
 */
@SpringBootTest(classes = CoreApplication.class)
class UpgradePipelineSmokePrecheckTest {

    private static final String OPERATOR = "smoke-precheck-operator";
    private static final String REMARK = "smoke-precheck-fixture";
    private static final String VERSION = "9.356.1";

    @Autowired private UpgradePlanService planService;
    @Autowired private UpgradePipelineAdvanceService advanceService;
    @Autowired private ReleaseManifestService manifestService;
    @Autowired private ClusterComponentService componentService;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanAll() {
        jdbcTemplate.update("DELETE FROM tp_upgrade_plan_step WHERE plan_id IN ("
                + "SELECT id FROM tp_upgrade_plan WHERE operator = ?)", OPERATOR);
        jdbcTemplate.update("DELETE FROM tp_upgrade_plan WHERE operator = ?", OPERATOR);
        jdbcTemplate.update("DELETE FROM tp_cluster_command WHERE operator = ?", OPERATOR);
        jdbcTemplate.update("DELETE FROM tp_notification WHERE dedup_key LIKE ?",
                "UPGRADE_STARTED:%" );
        jdbcTemplate.update("DELETE FROM tp_cluster_component WHERE node_id IN ("
                + "SELECT 'token:' || id FROM tp_cluster_enroll_token WHERE remark = ?)", REMARK);
        jdbcTemplate.update("DELETE FROM tp_cluster_enroll_token WHERE remark = ?", REMARK);
        jdbcTemplate.update("DELETE FROM tp_release_manifest WHERE version = ?", VERSION);
    }

    private long enrollPlatformToken() {
        return UpgradePipelineFixtures.enrollPlatformToken(jdbcTemplate, REMARK, "f");
    }

    private void reportEveryFamily(String node, String current, String target) {
        for (String family : WavePlanGenerator.WAVE_ORDER) {
            componentService.upsert(node, family, current, "heartbeat", ">=1.0", target);
        }
    }

    private void registerRelease() {
        List<String> matrix = new ArrayList<>();
        List<String> artifacts = new ArrayList<>();
        for (String family : WavePlanGenerator.WAVE_ORDER) {
            matrix.add("{\"component\":\"" + family + "\",\"support\":\">=1.0\",\"pinned\":\""
                    + VERSION + "\"}");
            artifacts.add("{\"component_family\":\"" + family + "\",\"url\":\"https://github.com"
                    + "/testpike/" + family + "-" + VERSION + ".jar\",\"sha256\":\""
                    + "2".repeat(64) + "\",\"size\":1}");
        }
        manifestService.register(new ReleaseRegisterInput(VERSION, "[" + String.join(",", matrix) + "]",
                "[]", null, null, null, "manual", "[" + String.join(",", artifacts) + "]", null));
    }

    private UpgradePlanInfo startedPlan() {
        UpgradePlanInfo plan = planService.create(new UpgradePlanCreateInput("platform",
                List.of(), null, null, null, VERSION, null, null, OPERATOR));
        return planService.start(plan.id());
    }

    private List<Map<String, Object>> queuedCommands() {
        return jdbcTemplate.queryForList(
                "SELECT id, command_type FROM tp_cluster_command WHERE operator = ?", OPERATOR);
    }

    @Test
    void advance_platformPlanWithoutVersionAnchor_brakesWithZeroCommands() {
        long tokenId = enrollPlatformToken();
        String node = "token:" + tokenId;
        registerRelease();
        reportEveryFamily(node, "1.0.0", VERSION);
        // The first wave family lost its current value after the plan was built:
        // the rollback baseline is unknown, so the swap must not be dispatched.
        UpgradePlanInfo plan = startedPlan();
        jdbcTemplate.update("UPDATE tp_cluster_component SET current_version = NULL"
                + " WHERE node_id = ? AND component_family = ?",
                node, WavePlanGenerator.WAVE_ORDER.get(0));

        advanceService.advanceOnce();

        assertTrue(queuedCommands().isEmpty(),
                "no swap command may be queued while the version anchor is missing");
        UpgradePlanInfo after = planService.get(plan.id());
        assertEquals("BRAKED", after.status(), "a missing version anchor must brake the plan");
        assertTrue(String.valueOf(after.brakeReason()).contains("版本锚"), // no-cjk-keep: assertion pins the user-visible reason wording
                "the brake reason must name the missing version anchor: " + after.brakeReason());
    }

    @Test
    void advance_platformPlanWithStaleHealthAnchor_brakesWithZeroCommands() {
        long tokenId = enrollPlatformToken();
        String node = "token:" + tokenId;
        registerRelease();
        reportEveryFamily(node, "1.0.0", VERSION);
        jdbcTemplate.update("UPDATE tp_cluster_component SET reported_at = now() - interval '72 hours'"
                + " WHERE node_id = ?", node);
        UpgradePlanInfo plan = startedPlan();

        advanceService.advanceOnce();

        assertTrue(queuedCommands().isEmpty(),
                "no swap command may be queued while the ledger report is stale");
        UpgradePlanInfo after = planService.get(plan.id());
        assertEquals("BRAKED", after.status(), "a stale health anchor must brake the plan");
        assertTrue(String.valueOf(after.brakeReason()).contains("上报"), // no-cjk-keep: assertion pins the user-visible reason wording
                "the brake reason must name the stale report: " + after.brakeReason());
    }
}
