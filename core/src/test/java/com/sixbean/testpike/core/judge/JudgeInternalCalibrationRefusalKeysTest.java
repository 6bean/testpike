package com.sixbean.testpike.core.judge;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.judge.api.controller.JudgeInternalController;
import com.sixbean.testpike.core.judge.api.controller.JudgeReviewInternalController;
import com.sixbean.testpike.core.judge.domain.component.CalibrationSampler;
import com.sixbean.testpike.core.judge.domain.component.JudgeCalibrationStats;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The judge internal doors and the calibration statistics refuse with a stable
 * message key so the reader-language sentence renders while the Chinese text
 * stays the readable fallback. Every refusal also carries the positional values
 * its sentence interpolates.
 */
class JudgeInternalCalibrationRefusalKeysTest {

    private static JudgeInternalController internalController() {
        return new JudgeInternalController(null, null, null, null, null, null, null);
    }

    private static void assertRefusalKey(ValidationException refusal, String expectedKey,
                                         Object... expectedParams) {
        assertNotNull(refusal.refusalKey(),
                "refusal must carry a dictionary key: " + refusal.getMessage());
        assertEquals(expectedKey, refusal.refusalKey().key());
        assertArrayEquals(expectedParams, refusal.refusalKey().params());
    }

    @Test
    void createRunRejectsMissingBodyWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> internalController().createRun(null));

        assertRefusalKey(refusal, "judge.internal.run_body_required");
    }

    @Test
    void publishEvalSetRejectsMissingBodyWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> internalController().publishEvalSet(null));

        assertRefusalKey(refusal, "judge.internal.evalset_body_required");
    }

    @Test
    void dispatchRejectsMissingBodyWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> internalController().dispatch(null));

        assertRefusalKey(refusal, "judge.internal.dispatch_body_required");
    }

    @Test
    void reviewRejectsMissingBodyWithKey() {
        JudgeReviewInternalController controller = new JudgeReviewInternalController(null, null);

        ValidationException refusal = assertThrows(ValidationException.class,
                () -> controller.review(null));

        assertRefusalKey(refusal, "judge.internal.review_body_required");
    }

    @Test
    void calibrationRejectsMissingPairsWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> JudgeCalibrationStats.spearman(null, List.of(1, 2)));

        assertRefusalKey(refusal, "judge.calibration.pairs_required");
    }

    @Test
    void calibrationRejectsMismatchedPairLengthWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> JudgeCalibrationStats.spearman(List.of(1, 2, 3), List.of(1, 2)));

        assertRefusalKey(refusal, "judge.calibration.pairs_mismatch", 3, 2);
    }

    @Test
    void calibrationRejectsBlankPairScoreWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> JudgeCalibrationStats.spearman(Arrays.asList(1, null), List.of(1, 2)));

        assertRefusalKey(refusal, "judge.calibration.pairs_blank_score");
    }

    @Test
    void samplerRejectsMissingCandidatesWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> CalibrationSampler.plan(null, 4, 0.0d, null, new java.util.Random(7L)));

        assertRefusalKey(refusal, "judge.calibration.samples_required");
    }

    @Test
    void samplerRejectsMissingParamsWithKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> CalibrationSampler.plan(List.of(), 4, 0.0d, null, new java.util.Random(7L)));

        assertRefusalKey(refusal, "judge.calibration.params_required");
    }
}
