package com.sixbean.testpike.core.llmconfig.infrastructure.remote.client;

import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.llmconfig.api.dto.LlmProbeReceipt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RestClient implementation of the core → ai-service trial-run leg
 * (draft-config trial run, RestGoldenReplayRouteClient posture: shared
 * RestClientInvoker so downstream refusals re-throw in business semantics
 * instead of being swallowed into 50000).
 * <p>The client is minted per call because the whole-call budget is a
 * hot-updated K8 key: the forward read timeout is always held at
 * max(own key, probe budget + 60s margin), so a raised probe timeout can
 * never be silently capped by a stale forward literal. R56 note: a
 * human-clicked trial probe is not a model-request inference hop; the
 * 60s factory budget is the named value of the trial-probe adjudication, and the
 * forward default 120s covers it with margin (registered exemption in
 * tools/config_default_contract_gate.py).
 * <p>Path guard: the URI mirrors LlmProbeInternalController
 * (class-level /internal/llm-probe + method-level /run) character by
 * character; the live full-path probe rides the piece-3 E2E window.
 */
@Component
public class RestLlmProbeClient implements LlmProbeClient {

    private final String aiBaseUrl;
    private final long forwardReadTimeoutSeconds;

    public RestLlmProbeClient(
            @Value("${aiservice.base-url:http://localhost:18084}") String aiBaseUrl,
            @Value("${ai.llm-probe.forward-read-timeout-seconds:120}") long forwardReadTimeoutSeconds) {
        this.aiBaseUrl = aiBaseUrl;
        this.forwardReadTimeoutSeconds = forwardReadTimeoutSeconds;
    }

    @Override
    public LlmProbeReceipt runProbe(String baseUrl, String apiKey, String modelName,
                                    String provider, String modelType, int timeoutSeconds,
                                    Integer embeddingDimension) {
        long budget = Math.max(forwardReadTimeoutSeconds, (long) timeoutSeconds + 60);
        RestClient rest = RestClientInvoker.defaultRestClient(aiBaseUrl, Duration.ofSeconds(budget));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("baseUrl", baseUrl);
        body.put("apiKey", apiKey);
        body.put("modelName", modelName);
        body.put("provider", provider);
        body.put("modelType", modelType);
        body.put("timeoutSeconds", timeoutSeconds);
        if (embeddingDimension != null) {
            body.put("embeddingDimension", embeddingDimension);
        }
        return RestClientInvoker.call(rest, HttpMethod.POST, "/internal/llm-probe/run",
                body, new ParameterizedTypeReference<Response<LlmProbeReceipt>>() {
                }, null);
    }
}
