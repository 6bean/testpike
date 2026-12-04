package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import static com.sixbean.testpike.core.common.domain.component.RefusalAssertions.assertKey;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key-anchor contract for the script size-limit refusals: each refusal carries
 * its stable dictionary key, the measured value and the limit as positional
 * parameters, and the English fallback still names both numbers.
 */
class ScriptLimitRefusalsTest {

    @Test
    void stepsExceededCarriesCountAndLimit() {
        assertKey(ScriptLimitRefusals.stepsExceeded(51, 50),
                "script.limit.steps_exceeded", 51, 50);
    }

    @Test
    void loopsExceededCarriesCountAndLimit() {
        ServiceException refusal = ScriptLimitRefusals.loopsExceeded(21, 20);
        assertKey(refusal, "script.limit.loops_exceeded", 21, 20);
        assertTrue(refusal.getMessage().contains("ai.script.max-loop"),
                "fallback sentence must name the config key: " + refusal.getMessage());
    }

    @Test
    void depthExceededCarriesDepthAndLimit() {
        ServiceException refusal = ScriptLimitRefusals.depthExceeded(6, 5);
        assertKey(refusal, "script.limit.depth_exceeded", 6, 5);
        assertTrue(refusal.getMessage().contains("ai.script.max-nest-depth"),
                "fallback sentence must name the config key: " + refusal.getMessage());
    }

    @Test
    void depthHardCapCarriesItsKey() {
        ServiceException refusal = ScriptLimitRefusals.depthHardCap();
        assertEquals("script.limit.depth_hard_cap", refusal.getMessageKey());
        assertEquals(0, refusal.getParams() == null ? 0 : refusal.getParams().length);
        assertTrue(refusal.getMessage().contains("1000"),
                "fallback sentence must name the hard cap");
    }
}
