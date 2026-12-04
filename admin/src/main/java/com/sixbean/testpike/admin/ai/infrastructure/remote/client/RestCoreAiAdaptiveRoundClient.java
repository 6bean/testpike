package com.sixbean.testpike.admin.ai.infrastructure.remote.client;

import com.sixbean.testpike.admin.ai.api.dto.AdaptiveRoundGenerateRequest;
import com.sixbean.testpike.admin.ai.api.dto.AdaptiveRoundResultView;
import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * RestClient implementation of the admin to core adaptive round leg.
 * <p>Posture mirrors RestCoreAiScenarioPreviewClient: shared RestClientInvoker so
 * core refusals re-throw in business semantics, X-Operator-Id passthrough for
 * the audit loop, and the request object is forwarded whole — never rebuilt
 * field by field (field-loss incident class, JourneyBridgeTest rule 1).
 * <p>Timeout: one batch runs several real model turns, so this leg carries its
 * own key, strictly above the inner core to ai-service leg (880s), otherwise
 * both legs expire in the same instant and surface as a paired failure.
 */
@Component
public class RestCoreAiAdaptiveRoundClient implements CoreAiAdaptiveRoundClient {

    private final RestClient rest;

    public RestCoreAiAdaptiveRoundClient(
            @Value("${core.base-url:http://localhost:8083}") String coreBaseUrl,
            @Value("${ai.adaptive.round-forward-read-timeout-seconds:940}") long forwardReadTimeoutSeconds) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl,
                Duration.ofSeconds(forwardReadTimeoutSeconds));
    }

    @Override
    public AdaptiveRoundResultView run(AdaptiveRoundGenerateRequest request, long operatorId) {
        return RestClientInvoker.call(rest, HttpMethod.POST, "/internal/ai-adaptive-rounds",
                request, new ParameterizedTypeReference<Response<AdaptiveRoundResultView>>() {
                }, operatorId);
    }
}
