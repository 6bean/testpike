package com.sixbean.testpike.core.ai.domain.service.impl;

import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchInput;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchResult;
import com.sixbean.testpike.core.ai.domain.service.AdaptiveRoundService;
import com.sixbean.testpike.core.ai.infrastructure.remote.client.AiServiceAdaptiveRoundClient;
import org.springframework.stereotype.Service;

/**
 * Stateless forwarder of the adaptive multi-round bridge. Only guard here is
 * the project anchor: a missing project is refused before the downstream call
 * so the ai-service leg never runs with an unanchored budget or routing.
 */
@Service
public class AdaptiveRoundServiceImpl implements AdaptiveRoundService {

    private final AiServiceAdaptiveRoundClient client;

    public AdaptiveRoundServiceImpl(AiServiceAdaptiveRoundClient client) {
        this.client = client;
    }

    @Override
    public AdaptiveRoundBatchResult run(AdaptiveRoundBatchInput input) {
        if (input.projectId() <= 0) {
            throw new ServiceException(
                    "The project id is invalid ({0} received) - pick the target project in the top bar, "
                            + "then start the adaptive multi-round generation again on the AI Generate page",
                    BizErrorCode.VALIDATION_ERROR, input.projectId())
                    .withMessageKey("ai.adaptiveRound.projectRequired", input.projectId());
        }
        return client.runBatch(input);
    }
}
