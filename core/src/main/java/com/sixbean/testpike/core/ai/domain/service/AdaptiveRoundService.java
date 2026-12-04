package com.sixbean.testpike.core.ai.domain.service;

import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchInput;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchResult;

/**
 * Bridge between the admin generation entry and the ai-service adaptive
 * multi-round door. Stateless on this leg: no state machine, no persistence —
 * the loop accounting and the conversation-case evidence live in ai-service.
 */
public interface AdaptiveRoundService {

    /** Runs one adaptive batch against the named target channel. */
    AdaptiveRoundBatchResult run(AdaptiveRoundBatchInput input);
}
