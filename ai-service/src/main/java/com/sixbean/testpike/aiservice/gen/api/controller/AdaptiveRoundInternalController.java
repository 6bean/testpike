package com.sixbean.testpike.aiservice.gen.api.controller;

import com.sixbean.testpike.aiservice.gen.api.dto.AdaptiveRoundRunRequest;
import com.sixbean.testpike.aiservice.gen.api.dto.AdaptiveRoundRunResult;
import com.sixbean.testpike.aiservice.gen.domain.service.AdaptiveRoundRunService;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Adaptive multi-round internal door: one batch per call, honest terminal shape
 * (round cap, all criteria covered, flat round or budget refusal).
 * <p>Single dispatch source discipline: this door drives the generator only; the
 * target call itself stays on the shared probe door, so no second dispatch face
 * exists. Produces conversation-case evidence and one eval-set sample through
 * their existing doors — no formal case is written directly and the draft
 * confirmation gate is untouched.
 */
@RestController
@RequestMapping("/internal/gen")
public class AdaptiveRoundInternalController {

    private final AdaptiveRoundRunService runService;

    public AdaptiveRoundInternalController(AdaptiveRoundRunService runService) {
        this.runService = runService;
    }

    /** Run one adaptive batch against the named target channel. */
    @PostMapping("/adaptive-round")
    public Response<AdaptiveRoundRunResult> run(@RequestBody AdaptiveRoundRunRequest request) {
        return Response.builderSuccess(runService.run(request));
    }
}
