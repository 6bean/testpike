package com.sixbean.testpike.admin.quality.infrastructure.remote.client;

import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.quality.api.dto.QualityInsightOverview;
import com.sixbean.testpike.admin.quality.api.dto.QualityPipelineOverview;
import com.sixbean.testpike.common.client.RestClientInvoker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;


@Component
public class RestCoreQualityClient implements CoreQualityClient {

    private final RestClient rest;

    public RestCoreQualityClient(@Value("${core.base-url:http://localhost:8083}") String coreBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl);
    }

    @Override
    public QualityPipelineOverview pipeline(Long projectId, String month) {
        MultiValueMap<String, String> query = new LinkedMultiValueMap<>();
        if (projectId != null) {
            query.add("projectId", projectId.toString());
        }
        if (month != null && !month.isBlank()) {
            query.add("month", month.trim());
        }
        String uri = UriComponentsBuilder.fromPath("/internal/quality/pipeline")
                .queryParams(query).build().encode().toUriString();
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<>() {
                }, UserContext.currentUserId());
    }

    @Override
    public QualityInsightOverview insight(Long projectId, int months) {
        MultiValueMap<String, String> query = new LinkedMultiValueMap<>();
        if (projectId != null) {
            query.add("projectId", projectId.toString());
        }
        query.add("months", Integer.toString(months));
        String uri = UriComponentsBuilder.fromPath("/internal/quality/insight")
                .queryParams(query).build().encode().toUriString();
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<>() {
                }, UserContext.currentUserId());
    }
}
