package com.sixbean.testpike.core.ai.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchInput;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchResult;
import com.sixbean.testpike.core.ai.domain.service.AdaptiveRoundService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptive multi-round internal door of the core service layer, consumed by the
 * admin generation entry. Internal routes are exempt from the 02 registry per
 * the established convention.
 * <p>Thin by design: the request object is forwarded as-is (same posture as
 * ScenarioPreviewInternalController) so the admin leg, core leg and ai-service
 * door all speak one field contract.
 */
@RestController
@RequestMapping("/internal/ai-adaptive-rounds")
public class AdaptiveRoundInternalController {

    private final AdaptiveRoundService adaptiveRoundService;

    public AdaptiveRoundInternalController(AdaptiveRoundService adaptiveRoundService) {
        this.adaptiveRoundService = adaptiveRoundService;
    }

    /** Runs one adaptive batch and returns the loop terminal shape. */
    @PostMapping
    public Response<AdaptiveRoundBatchResult> run(@RequestBody AdaptiveRoundBatchInput input) {
        return Response.builderSuccess(adaptiveRoundService.run(input));
    }
}
