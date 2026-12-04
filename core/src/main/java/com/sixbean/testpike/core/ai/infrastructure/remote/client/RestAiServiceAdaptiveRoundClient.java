package com.sixbean.testpike.core.ai.infrastructure.remote.client;

import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchInput;
import com.sixbean.testpike.core.ai.api.dto.AdaptiveRoundBatchResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RestClient implementation of the core to ai-service adaptive round leg.
 * <p>Posture mirrors RestAiServiceScenarioPreviewClient: shared
 * RestClientInvoker so downstream error codes re-throw as business exceptions
 * instead of being swallowed into 50000, and the read timeout is the per-leg
 * budget key sized above the downstream loop budget (several real model turns).
 * <p>Path guard: the URI mirrors ai-service's AdaptiveRoundInternalController
 * (class-level /internal/gen + method-level /adaptive-round) character by
 * character; the live full-path probe rides the L3 window.
 */
@Component
public class RestAiServiceAdaptiveRoundClient implements AiServiceAdaptiveRoundClient {

    private final RestClient rest;

    public RestAiServiceAdaptiveRoundClient(
            @Value("${aiservice.base-url:http://localhost:18084}") String aiBaseUrl,
            @Value("${ai.adaptive.round-read-timeout-seconds:880}") long readTimeoutSeconds) {
        this.rest = RestClientInvoker.defaultRestClient(aiBaseUrl,
                Duration.ofSeconds(readTimeoutSeconds));
    }

    @Override
    public AdaptiveRoundBatchResult runBatch(AdaptiveRoundBatchInput input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("projectId", input.projectId());
        body.put("taskId", input.taskId());
        body.put("targetType", input.targetType());
        body.put("seedScenario", input.seedScenario());
        body.put("acceptanceCriteria", input.acceptanceCriteria());
        return RestClientInvoker.call(rest, HttpMethod.POST, "/internal/gen/adaptive-round",
                body, new ParameterizedTypeReference<Response<AdaptiveRoundBatchResult>>() {
                }, null);
    }
}
