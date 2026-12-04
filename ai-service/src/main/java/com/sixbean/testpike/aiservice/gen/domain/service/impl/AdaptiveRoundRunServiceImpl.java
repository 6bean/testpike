package com.sixbean.testpike.aiservice.gen.domain.service.impl;

import com.sixbean.testpike.aiservice.gen.api.dto.AdaptiveRoundRunRequest;
import com.sixbean.testpike.aiservice.gen.api.dto.AdaptiveRoundRunResult;
import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundCaseGenerator;
import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundOutcome;
import com.sixbean.testpike.aiservice.gen.domain.component.AdaptiveRoundPorts;
import com.sixbean.testpike.aiservice.gen.domain.service.AdaptiveRoundRunService;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.stereotype.Service;

/**
 * Thin adapter between the internal door and the single adaptive-round
 * generator bean. It adds no judgement of its own: rounds, coverage, budget and
 * failure classification all stay inside the generator and its shared doors.
 * <p>A blank seed scenario is refused before any model or target call, and a
 * blank target channel falls back to the api channel (the only dispatchable one
 * today); a page channel is refused by the supervisor door, never faked.
 */
@Service
public class AdaptiveRoundRunServiceImpl implements AdaptiveRoundRunService {

    private final AdaptiveRoundCaseGenerator generator;

    public AdaptiveRoundRunServiceImpl(AdaptiveRoundCaseGenerator generator) {
        this.generator = generator;
    }

    @Override
    public AdaptiveRoundRunResult run(AdaptiveRoundRunRequest request) {
        if (request.seedScenario() == null || request.seedScenario().isBlank()) {
            throw new ServiceException("seedScenario is required: post projectId, taskId, "
                    + "seedScenario and acceptanceCriteria to /internal/gen/adaptive-round");
        }
        String targetType = request.targetType() == null || request.targetType().isBlank()
                ? AdaptiveRoundPorts.TARGET_API : request.targetType();
        AdaptiveRoundOutcome outcome = generator.generate(request.projectId(), request.taskId(),
                targetType, request.seedScenario(), request.acceptanceCriteria());
        return new AdaptiveRoundRunResult(outcome.stopReason().name(), outcome.events().size(),
                outcome.flatRounds(), outcome.transcript());
    }
}
