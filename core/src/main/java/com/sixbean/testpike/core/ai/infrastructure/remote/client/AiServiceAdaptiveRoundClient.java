package com.sixbean.testpike.core.ai.infrastructure.remote.client;

import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchInput;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchResult;

/**
 * Core to ai-service leg of the adaptive multi-round door
 * ({@code POST /internal/gen/adaptive-round}); RestAiServiceScenarioPreviewClient
 * posture: one batch is one call, never retried on this leg.
 */
public interface AiServiceAdaptiveRoundClient {

    /** Runs one adaptive batch downstream; the request object is the wire body. */
    AdaptiveRoundBatchResult runBatch(AdaptiveRoundBatchInput input);
}
