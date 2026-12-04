package com.sixbean.testpike.aiservice.gen.domain.service;

import com.sixbean.testpike.aiservice.gen.api.dto.AdaptiveRoundRunRequest;
import com.sixbean.testpike.aiservice.gen.api.dto.AdaptiveRoundRunResult;

/**
 * Entry service of the adaptive multi-round generator: validates the door body,
 * normalises the target channel and maps the finished batch onto the door shape.
 * The round drive itself stays in the single generator component.
 */
public interface AdaptiveRoundRunService {

    /** Run one adaptive batch and return its terminal shape. */
    AdaptiveRoundRunResult run(AdaptiveRoundRunRequest request);
}
