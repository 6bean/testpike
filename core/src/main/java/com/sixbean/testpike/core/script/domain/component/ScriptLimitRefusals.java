package com.sixbean.testpike.core.script.domain.component;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Single-source refusal wording for the script size limits: step count, loop
 * count, nesting depth and the hard safety cap on nesting.
 *
 * <p>Every sentence names the measured value and the configured limit, quotes
 * the on-screen entry that repairs it and states the next action. Each refusal
 * carries its stable dictionary key plus positional values; the English
 * sentence stays as the fallback for clients that cannot render the key.
 */
public final class ScriptLimitRefusals {

    private ScriptLimitRefusals() {
    }

    public static ServiceException stepsExceeded(int nodes, int maxSteps) {
        String message = "The script has " + nodes + " steps, above the " + maxSteps
                + "-step limit set by the config key ai.script.max-steps - split the case into"
                + " smaller cases under \"Case management\", or raise the limit under"
                + " \"System settings > Parameter configuration\", then retry the save";
        return new ServiceException(message, BizErrorCode.SCRIPT_LIMIT_EXCEEDED)
                .withMessageKey("script.limit.steps_exceeded", nodes, maxSteps);
    }

    public static ServiceException loopsExceeded(int loops, int maxLoop) {
        String message = "The script contains " + loops + " loop steps, above the " + maxLoop
                + "-loop limit set by the config key ai.script.max-loop - reduce the loops on the"
                + " script editing page, or raise the limit under"
                + " \"System settings > Parameter configuration\", then retry the save";
        return new ServiceException(message, BizErrorCode.SCRIPT_LIMIT_EXCEEDED)
                .withMessageKey("script.limit.loops_exceeded", loops, maxLoop);
    }

    public static ServiceException depthExceeded(int depth, int maxDepth) {
        String message = "The script nesting depth is " + depth + ", above the depth limit " + maxDepth
                + " set by the config key ai.script.max-nest-depth - flatten the nested steps on the"
                + " script editing page, or raise the limit under"
                + " \"System settings > Parameter configuration\", then retry the save";
        return new ServiceException(message, BizErrorCode.SCRIPT_LIMIT_EXCEEDED)
                .withMessageKey("script.limit.depth_exceeded", depth, maxDepth);
    }

    public static ServiceException depthHardCap() {
        String message = "The script nesting went past 1000 levels, the hard safety cap - open the case"
                + " from \"Case management\" into the script editing page, flatten the inner steps of"
                + " the action JSON into the outer steps array, then retry the save";
        return new ServiceException(message, BizErrorCode.SCRIPT_LIMIT_EXCEEDED)
                .withMessageKey("script.limit.depth_hard_cap");
    }
}
