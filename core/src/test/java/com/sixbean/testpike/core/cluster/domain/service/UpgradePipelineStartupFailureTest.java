package com.sixbean.testpike.core.cluster.domain.service;

import com.sixbean.testpike.core.CoreApplication;
import com.sixbean.testpike.core.cluster.api.dto.ClusterComponentInfo;
import com.sixbean.testpike.core.cluster.api.dto.ReleaseRegisterInput;
import com.sixbean.testpike.core.cluster.api.dto.UpgradePlanCreateInput;
import com.sixbean.testpike.core.cluster.api.dto.UpgradePlanInfo;
import com.sixbean.testpike.core.cluster.api.dto.UpgradePlanStepView;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Startup-failure brake on the platform wave path: a landed swap receipt means
 * the package was installed, not that the new version came up. A host that
 * keeps reporting the old version as running after the landing is a startup
 * failure; consecutive misses across attempts park the new version as pending
 * confirmation and stop the plan instead of stacking further waves on a host
 * that did not come back.
 * <p>Acceptance face pinned here:
 * 1) one landing miss counts exactly one attempt and holds the next wave (the
 * plan stays RUNNING, the ledger row keeps the streak, nothing is parked yet);
 * 2) misses reaching the configured threshold brake the plan and stamp the
 * ledger row as pending confirmation, naming node, family and version;
 * 3) a host that reports the target version resets the streak, clears the
 * parking stamp and lets the next wave proceed;
 * 4) a rollback wave never counts misses (the ledger legitimately still shows
 * the version the rollback left behind while the revert is settling).
 * <p>No mocks: the real dev database carries ledger, manifest, token, plan and
 * the command queue end to end.
 */
@SpringBootTest(classes = CoreApplication.class)
class UpgradePipelineStartupFailureTest {

    private static final String OPERATOR = "startup-failure-operator";
    private static final String REMARK = "startup-failure-fixture";
    private static final String VERSION = "9.357.1";
    private static final String GOOD_VERSION = "9.356.0";
    private static final String OLD_VERSION = "1.0.0";

    private final UpgradePlanService planService;
    private final UpgradePipelineAdvanceService advanceService;
    private final ReleaseManifestService manifestService;
    private final ClusterComponentService componentService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    UpgradePipelineStartupFailureTest(UpgradePlanService planService,
                                      UpgradePipelineAdvanceService advanceService,
                                      ReleaseManifestService manifestService,
                                      ClusterComponentService componentService,
                                      JdbcTemplate jdbcTemplate) {
        this.planService = planService;
        this.advanceService = advanceService;
        this.manifestService = manifestService;
        this.componentService = componentService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @BeforeEach
    @AfterEach
    void cleanAll() {
        UpgradePipelineFixtures.deletePlanState(jdbcTemplate, OPERATOR, REMARK,
                VERSION, GOOD_VERSION);
    }

    private long enrollPlatformToken() {
        return UpgradePipelineFixtures.enrollPlatformToken(jdbcTemplate, REMARK, "a");
    }

    private void reportEveryFamily(String node, String current, String target) {
        for (String family : WavePlanGenerator.WAVE_ORDER) {
            componentService.upsert(node, family, current, "heartbeat", ">=1.0", target);
        }
    }

    private void registerRelease(String version) {
        List<String> matrix = new ArrayList<>();
        List<String> artifacts = new ArrayList<>();
        for (String family : WavePlanGenerator.WAVE_ORDER) {
            matrix.add("{\"component\":\"" + family + "\",\"support\":\">=1.0\",\"pinned\":\""
                    + version + "\"}");
            artifacts.add("{\"component_family\":\"" + family + "\",\"url\":\"https://github.com"
                    + "/testpike/" + family + "-" + version + ".jar\",\"sha256\":\""
                    + "3".repeat(64) + "\",\"size\":1}");
        }
        manifestService.register(new ReleaseRegisterInput(version, "[" + String.join(",", matrix) + "]",
                "[]", null, null, null, "manual", "[" + String.join(",", artifacts) + "]", null));
    }

    private UpgradePlanInfo startedPlan() {
        UpgradePlanInfo plan = planService.create(new UpgradePlanCreateInput("platform",
                List.of(), null, null, null, VERSION, null, null, OPERATOR));
        return planService.start(plan.id());
    }

    /** Dispatch wave one, then land its receipt. */
    private void landFirstWave(UpgradePlanInfo plan) {
        advanceService.advanceOnce();
        jdbcTemplate.update("UPDATE tp_cluster_command SET status = 3 WHERE operator = ?", OPERATOR);
        advanceService.advanceOnce();
    }

    /** A heartbeat after the swap: the host still reports the old version running. */
    private void heartbeatOldVersion(String node) {
        for (String family : WavePlanGenerator.WAVE_ORDER) {
            componentService.upsert(node, family, OLD_VERSION, "heartbeat", ">=1.0", VERSION);
        }
    }

    private Map<String, Object> ledgerRow(String node, String family) {
        return jdbcTemplate.queryForMap("SELECT current_version, startup_failure_streak,"
                + " startup_failure_version, pending_confirmation_at FROM tp_cluster_component"
                + " WHERE node_id = ? AND component_family = ?", node, family);
    }

    @Test
    void advance_landedVersionNotRunning_countsOneAttemptAndHoldsNextWave() {
        long tokenId = enrollPlatformToken();
        String node = "token:" + tokenId;
        registerRelease(VERSION);
        reportEveryFamily(node, OLD_VERSION, VERSION);
        UpgradePlanInfo plan = startedPlan();
        String firstFamily = WavePlanGenerator.WAVE_ORDER.get(0);
        landFirstWave(plan);
        // One heartbeat after the landing still reports the old version running.
        heartbeatOldVersion(node);

        advanceService.advanceOnce();

        Map<String, Object> row = ledgerRow(node, firstFamily);
        assertEquals(1, ((Number) row.get("startup_failure_streak")).intValue(),
                "a landing that left the old version running counts one attempt");
        assertEquals(VERSION, row.get("startup_failure_version"),
                "the streak must remember which version it refers to");
        assertNull(row.get("pending_confirmation_at"), "below the threshold the row is not parked");
        assertEquals("RUNNING", planService.get(plan.id()).status(),
                "below the threshold the plan keeps waiting instead of braking");
        assertEquals(1, queuedCommands().size(),
                "the next wave must not be stacked on a host that has not come back on the new version");
    }

    @Test
    void advance_repeatedMissesReachingThreshold_brakeAndMarkPendingConfirmation() {
        long tokenId = enrollPlatformToken();
        String node = "token:" + tokenId;
        registerRelease(VERSION);
        reportEveryFamily(node, OLD_VERSION, VERSION);
        UpgradePlanInfo plan = startedPlan();
        String firstFamily = WavePlanGenerator.WAVE_ORDER.get(0);
        landFirstWave(plan);
        // Two earlier attempts on the same version already missed the landing.
        jdbcTemplate.update("UPDATE tp_cluster_component SET startup_failure_streak = 2,"
                        + " startup_failure_version = ?, startup_failure_seen_at = now() - interval '2 hours'"
                        + " WHERE node_id = ? AND component_family = ?",
                VERSION, node, firstFamily);
        // A further heartbeat still reports the old version running.
        heartbeatOldVersion(node);

        advanceService.advanceOnce();

        Map<String, Object> row = ledgerRow(node, firstFamily);
        assertEquals(3, ((Number) row.get("startup_failure_streak")).intValue(),
                "the third consecutive miss is counted");
        assertNotNull(row.get("pending_confirmation_at"),
                "reaching the threshold parks the new version as pending confirmation");
        UpgradePlanInfo after = planService.get(plan.id());
        assertEquals("BRAKED", after.status(), "reaching the threshold brakes the plan");
        String reason = String.valueOf(after.brakeReason());
        assertTrue(reason.contains(firstFamily) && reason.contains(VERSION) // no-cjk-keep: assertion pins the user-visible reason wording
                        && reason.contains("待确认"), // no-cjk-keep: assertion pins the user-visible reason wording
                "the brake reason must name node family, version and the parked state: " + reason);
        assertEquals(1, queuedCommands().size(), "no further wave is dispatched on a braked plan");
        // The upgrade center reads the same ledger row: the parking stamp and the
        // streak must surface through the component read, otherwise the page has no
        // way to show the pending-confirmation state.
        ClusterComponentInfo parked = componentService.listAll().stream()
                .filter(info -> node.equals(info.nodeId()) && firstFamily.equals(info.componentFamily()))
                .findFirst().orElseThrow();
        assertEquals(3, parked.startupFailureStreak(),
                "the ledger read exposes the consecutive-miss streak");
        assertNotNull(parked.pendingConfirmationAt(),
                "the ledger read exposes the pending-confirmation stamp to the upgrade center");
    }

    @Test
    void advance_targetVersionReported_resetsStreakAndLetsNextWaveProceed() {
        long tokenId = enrollPlatformToken();
        String node = "token:" + tokenId;
        registerRelease(VERSION);
        reportEveryFamily(node, OLD_VERSION, VERSION);
        UpgradePlanInfo plan = startedPlan();
        String firstFamily = WavePlanGenerator.WAVE_ORDER.get(0);
        landFirstWave(plan);
        jdbcTemplate.update("UPDATE tp_cluster_component SET startup_failure_streak = 2,"
                        + " pending_confirmation_at = now(), startup_failure_version = ?"
                        + " WHERE node_id = ? AND component_family = ?",
                VERSION, node, firstFamily);
        // The host finally comes back on the new version.
        componentService.upsert(node, firstFamily, VERSION, "heartbeat", ">=1.0", VERSION);

        advanceService.advanceOnce();

        Map<String, Object> row = ledgerRow(node, firstFamily);
        assertEquals(0, ((Number) row.get("startup_failure_streak")).intValue(),
                "a host running the target version resets the streak");
        assertNull(row.get("pending_confirmation_at"), "the parking stamp is cleared once the version lands");
        assertEquals("RUNNING", planService.get(plan.id()).status());
        assertEquals(2, queuedCommands().size(), "the confirmed landing lets the next wave dispatch");
    }

    @Test
    void advance_rollbackWave_neverCountsMisses() {
        long tokenId = enrollPlatformToken();
        String node = "token:" + tokenId;
        registerRelease(VERSION);
        registerRelease(GOOD_VERSION);
        reportEveryFamily(node, VERSION, VERSION);
        jdbcTemplate.update("UPDATE tp_cluster_component SET last_known_good = ?"
                + " WHERE node_id = ?", GOOD_VERSION, node);
        UpgradePlanInfo plan = planService.createRollbackPlan(OPERATOR);
        planService.start(plan.id());
        String lastFamily = WavePlanGenerator.WAVE_ORDER.get(WavePlanGenerator.WAVE_ORDER.size() - 1);
        landFirstWave(plan);

        advanceService.advanceOnce();

        Map<String, Object> row = ledgerRow(node, lastFamily);
        assertEquals(0, ((Number) row.get("startup_failure_streak")).intValue(),
                "a rollback wave never counts as a startup failure");
        assertNull(row.get("pending_confirmation_at"));
        assertEquals("RUNNING", planService.get(plan.id()).status());
        assertEquals(2, queuedCommands().size(), "the rollback continues to the next wave");
    }

    @Test
    void createRollbackPlan_targetsTheVersionStillRunning_whenTheLandedBuildNeverCameUp() {
        long tokenId = enrollPlatformToken();
        String node = "token:" + tokenId;
        registerRelease(VERSION);
        reportEveryFamily(node, OLD_VERSION, VERSION);
        UpgradePlanInfo plan = startedPlan();
        String firstFamily = WavePlanGenerator.WAVE_ORDER.get(0);
        landFirstWave(plan);
        jdbcTemplate.update("UPDATE tp_cluster_component SET startup_failure_streak = 3,"
                        + " startup_failure_version = ?, pending_confirmation_at = now()"
                        + " WHERE node_id = ? AND component_family = ?",
                VERSION, node, firstFamily);
        assertEquals(VERSION, jdbcTemplate.queryForObject(
                        "SELECT last_known_good FROM tp_cluster_component"
                                + " WHERE node_id = ? AND component_family = ?",
                        String.class, node, firstFamily),
                "the landing receipt stamps the swapped target as last-known-good");

        UpgradePlanInfo rollback = planService.createRollbackPlan(OPERATOR);

        List<UpgradePlanStepView> steps = planService.steps(rollback.id());
        List<UpgradePlanStepView> rescue = steps.stream()
                .filter(step -> firstFamily.equals(step.componentFamily())).toList();
        assertEquals(1, rescue.size(), "the parked row is offered for rescue");
        assertEquals(OLD_VERSION, rescue.get(0).targetVersion(),
                "the rescue target is the version the host still reports running,"
                        + " never the parked build that refuses to start");
    }

    private List<Map<String, Object>> queuedCommands() {
        return jdbcTemplate.queryForList(
                "SELECT id, command_type FROM tp_cluster_command WHERE operator = ?", OPERATOR);
    }
}
