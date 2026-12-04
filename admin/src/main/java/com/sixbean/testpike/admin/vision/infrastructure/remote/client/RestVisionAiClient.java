package com.sixbean.testpike.admin.vision.infrastructure.remote.client;

import com.sixbean.testpike.admin.vision.api.dto.VisionFeatureView;
import com.sixbean.testpike.admin.vision.api.dto.VisionRerunReceiptView;
import com.sixbean.testpike.admin.vision.api.dto.VisionRunView;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.common.client.RestClientInvoker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Optional;

/**
 * RestClient implementation of the vision ledger bridge. Same posture as
 * RestJudgeAiClient: ai-service business refusals re-throw in their own codes
 * and reason keys through the shared invoker, so the drawer shows the real
 * reason instead of a generic bridge error.
 */
@Component
public class RestVisionAiClient implements VisionAiClient {

    private final RestClient rest;

    public RestVisionAiClient(@Value("${aiservice.base-url:http://localhost:18084}") String aiBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(aiBaseUrl);
    }

    @Override
    public List<VisionFeatureView> features() {
        return RestClientInvoker.call(rest, HttpMethod.GET, "/internal/vision/features", null,
                new ParameterizedTypeReference<>() {
                }, UserContext.currentUserId());
    }

    @Override
    public List<VisionRunView> runs(String feature, String targetType, String targetId, int limit) {
        String uri = UriComponentsBuilder.fromPath("/internal/vision/runs")
                .queryParamIfPresent("feature", Optional.ofNullable(feature).filter(s -> !s.isBlank()))
                .queryParamIfPresent("targetType", Optional.ofNullable(targetType).filter(s -> !s.isBlank()))
                .queryParamIfPresent("targetId", Optional.ofNullable(targetId).filter(s -> !s.isBlank()))
                .queryParam("limit", limit)
                .build().encode().toUriString();
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<>() {
                }, UserContext.currentUserId());
    }

    @Override
    public VisionRunView one(long runId) {
        return RestClientInvoker.call(rest, HttpMethod.GET, "/internal/vision/runs/" + runId, null,
                new ParameterizedTypeReference<>() {
                }, UserContext.currentUserId());
    }

    @Override
    public VisionRerunReceiptView rerun(long runId) {
        return RestClientInvoker.call(rest, HttpMethod.POST,
                "/internal/vision/runs/" + runId + "/rerun", null,
                new ParameterizedTypeReference<>() {
                }, UserContext.currentUserId());
    }
}
