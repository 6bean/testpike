package com.sixbean.testpike.admin.ai.infrastructure.remote.client;

import com.sixbean.testpike.admin.ai.api.dto.AdaptiveRoundGenerateRequest;
import com.sixbean.testpike.admin.ai.api.dto.AdaptiveRoundResultView;

/**
 * admin to core leg of the adaptive multi-round door
 * ({@code POST /internal/ai-adaptive-rounds}). Core owns the ai-service leg and
 * the budget door; this bridge only guards and forwards.
 */
public interface CoreAiAdaptiveRoundClient {

    /**
     * Runs one adaptive batch; the request object is the wire body.
     *
     * @param operatorId caller id, passed through for the audit loop
     * @return loop terminal shape (stop reason, round counts, transcript)
     */
    AdaptiveRoundResultView run(AdaptiveRoundGenerateRequest request, long operatorId);
}
