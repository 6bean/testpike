package com.sixbean.testpike.aiservice.vision.domain.service.impl;

import com.sixbean.testpike.aiservice.vision.api.dto.VisionRerunReceipt;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunFinishRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunOpenRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunView;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger;
import com.sixbean.testpike.aiservice.vision.domain.service.VisionRunService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Live-database proof of the vision run service: booking, the single-live-run
 * guard per target, sealing a run, the previous-answer lookup used by the
 * comparison window, the re-run receipt that points at the existing picture
 * door, and the retention sweep.
 */
@SpringBootTest
class VisionRunServiceImplTest {

    private static final String TARGET_PREFIX = "vision-it-";
    private static final String FEATURE_SUMMARY = "prototype-summary";
    private static final String FEATURE_TRANSCRIPT = "verbatim-transcript";

    @Autowired
    private VisionRunService visionRunService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearRows() {
        jdbcTemplate.update("DELETE FROM tp_vision_run WHERE target_id LIKE ?", TARGET_PREFIX + "%");
    }

    private String newTarget() {
        return TARGET_PREFIX + UUID.randomUUID();
    }

    private VisionRunView open(String feature, String targetId, String digest) {
        return visionRunService.open(new VisionRunOpenRequest(feature,
                VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE, targetId, digest, "v3", "vision-model"));
    }

    private VisionRunView seal(VisionRunView running) {
        return visionRunService.finish(running.id(), new VisionRunFinishRequest(
                VisionRunLedger.STATUS_SUCCEEDED, "{\"page\":\"order list\"}", null, null, 120, 45, 900));
    }

    @Test
    void openBooksARunningRowForTheTarget() {
        String targetId = newTarget();

        VisionRunView view = open(FEATURE_SUMMARY, targetId, "digest-a");

        assertTrue(view.id() > 0L, "a booked run must answer its row id");
        assertEquals(VisionRunLedger.STATUS_RUNNING, view.status());
        assertEquals(FEATURE_SUMMARY, view.feature());
        assertEquals(VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE, view.targetType());
        assertEquals(targetId, view.targetId());
        assertEquals("digest-a", view.inputDigest());
        assertEquals("v3", view.promptVersion());
        assertNotNull(view.createdAt());
        assertNull(view.finishedAt());
    }

    @Test
    void openRefusesASecondLiveRunForTheSameTargetAndNamesIt() {
        String targetId = newTarget();
        open(FEATURE_SUMMARY, targetId, "digest-a");

        VisionRunView refused = open(FEATURE_SUMMARY, targetId, "digest-a");

        assertEquals(VisionRunLedger.STATUS_REFUSED, refused.status());
        assertEquals(VisionRunServiceImpl.KEY_ALREADY_RUNNING, refused.errorKey());
        assertTrue(refused.errorText().contains(targetId),
                "the refusal must name the target whose run is still live: " + refused.errorText());
        Integer live = jdbcTemplate.queryForObject(
                "SELECT count(1) FROM tp_vision_run WHERE target_id = ? AND status = 'running'",
                Integer.class, targetId);
        assertEquals(1, live, "the second attempt must not book a row");
    }

    @Test
    void openAcceptsANewRunOnceThePreviousRunSealed() {
        String targetId = newTarget();
        VisionRunView first = seal(open(FEATURE_SUMMARY, targetId, "digest-a"));

        VisionRunView second = open(FEATURE_SUMMARY, targetId, "digest-b");

        assertTrue(second.id() > first.id(), "a sealed run no longer blocks the same target");
        assertEquals(VisionRunLedger.STATUS_RUNNING, second.status());
    }

    @Test
    void finishSealsTheRunningRowWithOutputAndUsage() {
        VisionRunView running = open(FEATURE_SUMMARY, newTarget(), "digest-a");

        VisionRunView sealed = seal(running);

        assertEquals(running.id(), sealed.id());
        assertEquals(VisionRunLedger.STATUS_SUCCEEDED, sealed.status());
        // jsonb re-renders the stored document, so compare its content, not its spacing.
        assertTrue(sealed.outputJson().contains("\"page\"") && sealed.outputJson().contains("order list"),
                "the sealed row must carry the structured answer: " + sealed.outputJson());
        assertEquals(120, sealed.promptTokens());
        assertEquals(45, sealed.completionTokens());
        assertEquals(900, sealed.durationMs());
        assertNotNull(sealed.finishedAt());
    }

    @Test
    void secondFinishKeepsTheFirstSeal() {
        VisionRunView sealed = seal(open(FEATURE_SUMMARY, newTarget(), "digest-a"));

        VisionRunView again = visionRunService.finish(sealed.id(), new VisionRunFinishRequest(
                VisionRunLedger.STATUS_FAILED, null, "vision.run.boom", "late failure", 1, 1, 1));

        assertEquals(VisionRunLedger.STATUS_SUCCEEDED, again.status(),
                "a terminal row keeps its first terminal state");
        assertTrue(again.outputJson().contains("order list"),
                "the late finish must not overwrite the first answer: " + again.outputJson());
    }

    @Test
    void finishOfAnUnknownRunAnswersARefusalNamingTheMissingRow() {
        VisionRunView refused = visionRunService.finish(9_999_999_999L, new VisionRunFinishRequest(
                VisionRunLedger.STATUS_SUCCEEDED, "{}", null, null, null, null, null));

        assertEquals(VisionRunLedger.STATUS_REFUSED, refused.status());
        assertEquals(VisionRunServiceImpl.KEY_RUN_MISSING, refused.errorKey());
    }

    @Test
    void finishRefusesANonTerminalStatus() {
        VisionRunView running = open(FEATURE_SUMMARY, newTarget(), "digest-a");

        assertThrows(IllegalArgumentException.class, () -> visionRunService.finish(running.id(),
                new VisionRunFinishRequest(VisionRunLedger.STATUS_RUNNING, null, null, null,
                        null, null, null)));
    }

    @Test
    void latestSameInputAnswersThePreviousSuccessForTheSameDigest() {
        String targetId = newTarget();
        VisionRunView sealed = seal(open(FEATURE_SUMMARY, targetId, "digest-shared"));

        VisionRunView hit = visionRunService
                .latestSameInput(FEATURE_SUMMARY, "digest-shared")
                .orElseThrow();
        assertEquals(sealed.id(), hit.id());

        assertTrue(visionRunService.latestSameInput(FEATURE_SUMMARY, "digest-other").isEmpty(),
                "an unseen digest must not answer a previous run");
        assertTrue(visionRunService.latestSameInput(FEATURE_SUMMARY, " ").isEmpty());
    }

    @Test
    void rerunPointsAtTheExistingPictureDoorInsteadOfOpeningASecondPath() {
        String targetId = newTarget();
        VisionRunView sealed = seal(open(FEATURE_SUMMARY, targetId, "digest-a"));

        VisionRerunReceipt receipt = visionRunService.rerun(sealed.id());

        assertEquals(VisionRerunReceipt.OUTCOME_EXISTING_DOOR, receipt.outcome());
        assertEquals(VisionFeatureRegistry.DOOR_DOCUMENT_IMAGE, receipt.door());
        assertEquals(targetId, receipt.params().get("targetId"));
        Long rows = jdbcTemplate.queryForObject(
                "SELECT count(1) FROM tp_vision_run WHERE target_id = ?", Long.class, targetId);
        assertEquals(1L, rows, "pointing at the door must not book a second ledger row");
    }

    @Test
    void rerunRefusesAFaceWithoutADoorAndCarriesTheReasonKey() {
        String targetId = newTarget();
        VisionRunView sealed = seal(open(FEATURE_TRANSCRIPT, targetId, "digest-a"));

        VisionRerunReceipt receipt = visionRunService.rerun(sealed.id());

        assertEquals(VisionRerunReceipt.OUTCOME_REFUSED, receipt.outcome());
        assertEquals(VisionFeatureRegistry.REASON_TRANSCRIPT_LEVEL, receipt.reasonKey());
        assertEquals(FEATURE_TRANSCRIPT, receipt.params().get("feature"));
        assertEquals(targetId, receipt.params().get("targetId"));
    }

    @Test
    void rerunOfAnUnknownLedgerRowIsRefused() {
        VisionRerunReceipt receipt = visionRunService.rerun(9_999_999_999L);

        assertEquals(VisionRerunReceipt.OUTCOME_REFUSED, receipt.outcome());
        assertEquals(VisionRunServiceImpl.KEY_RUN_MISSING, receipt.reasonKey());
    }

    @Test
    void expireBeforeDropsOnlyRowsOlderThanTheCutoff() {
        String staleTarget = newTarget();
        String freshTarget = newTarget();
        VisionRunView stale = open(FEATURE_SUMMARY, staleTarget, "digest-stale");
        open(FEATURE_SUMMARY, freshTarget, "digest-fresh");
        jdbcTemplate.update("UPDATE tp_vision_run SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minus(120, ChronoUnit.DAYS)), stale.id());

        int removed = visionRunService.expireBefore(Instant.now().minus(90, ChronoUnit.DAYS));

        assertEquals(1, removed);
        assertTrue(visionRunService.findById(stale.id()).isEmpty());
        Long fresh = jdbcTemplate.queryForObject(
                "SELECT count(1) FROM tp_vision_run WHERE target_id = ?", Long.class, freshTarget);
        assertEquals(1L, fresh);
    }

    @Test
    void listAnswersTheNewestRowsForTheTarget() {
        String targetId = newTarget();
        VisionRunView first = seal(open(FEATURE_SUMMARY, targetId, "digest-a"));
        VisionRunView second = open(FEATURE_SUMMARY, targetId, "digest-b");

        var rows = visionRunService.list(FEATURE_SUMMARY,
                VisionFeatureRegistry.TARGET_DOCUMENT_IMAGE, targetId, 10);

        assertEquals(2, rows.size());
        assertEquals(second.id(), rows.get(0).id(), "newest first");
        assertEquals(first.id(), rows.get(1).id());
    }

    @Test
    void listKeepsEveryFilterOpenWhenNoneIsChosen() {
        String targetId = newTarget();
        seal(open(FEATURE_SUMMARY, targetId, "digest-open"));

        var rows = visionRunService.list(null, null, null, 50);

        assertTrue(rows.stream().anyMatch(row -> targetId.equals(row.targetId())),
                "an all-open filter must answer the booked rows instead of failing on a null binding");
    }
}
