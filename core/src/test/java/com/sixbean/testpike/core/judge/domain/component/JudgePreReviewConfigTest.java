package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.core.executor.domain.component.InMemoryConfigServiceStub;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * L2 contract for the pre-review band loading (config face of the gate).
 *
 * <p>Dirty or out-of-range stored values must fall back to the shipped
 * defaults instead of poisoning the gate, and the pass line must be read
 * from the existing calibration key rather than a duplicated threshold.
 * Consumes the shared in-memory config stub (no second fake).</p>
 */
class JudgePreReviewConfigTest {

    @Test
    void absentKeysFallBackToShippedDefaults() {
        JudgePreReviewConfig config = new JudgePreReviewConfig(new InMemoryConfigServiceStub(Map.of()));
        JudgePreReviewParams params = config.load();
        assertEquals(60, params.passThreshold());
        assertEquals(10, params.consensusBand());
        assertEquals(5, params.boundaryMargin());
    }

    @Test
    void storedValuesAreHonouredIncludingPassLineReusedFromCalibrationKey() {
        JudgePreReviewConfig config = new JudgePreReviewConfig(new InMemoryConfigServiceStub(Map.of(
                "judge.calibration.pass-threshold", "70",
                "judge.prereview.consensus-band", "0",
                "judge.prereview.boundary-margin", "3")));
        JudgePreReviewParams params = config.load();
        assertEquals(70, params.passThreshold());
        assertEquals(0, params.consensusBand());
        assertEquals(3, params.boundaryMargin());
    }

    @Test
    void dirtyOrOutOfRangeValuesFallBackPerKey() {
        JudgePreReviewConfig config = new JudgePreReviewConfig(new InMemoryConfigServiceStub(Map.of(
                "judge.prereview.consensus-band", "abc",
                "judge.prereview.boundary-margin", "140")));
        JudgePreReviewParams params = config.load();
        assertEquals(10, params.consensusBand());
        assertEquals(5, params.boundaryMargin());
        assertEquals(60, params.passThreshold());
    }
}
