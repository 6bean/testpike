package com.sixbean.testpike.admin.knowledge.infrastructure.remote.client;

import com.sixbean.testpike.admin.ai.api.dto.AiTaskEventView;
import com.sixbean.testpike.admin.knowledge.api.dto.KnowledgeRebuildRunView;
import com.sixbean.testpike.admin.knowledge.api.dto.KnowledgeSearchHit;
import com.sixbean.testpike.admin.knowledge.api.dto.KnowledgeSearchParams;
import com.sixbean.testpike.common.client.RestClientInvoker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;


@Component
public class RestKnowledgeAiClient implements KnowledgeAiClient {

    private final RestClient rest;

    public RestKnowledgeAiClient(
            @Value("${aiservice.base-url:http://localhost:18084}") String aiBaseUrl) {
        // The rebuild itself runs behind a run token, so every door here is a
        // short exchange (start / snapshot / one event window) and keeps the
        // shared internal read budget instead of a long rebuild read.
        this.rest = RestClientInvoker.defaultRestClient(aiBaseUrl);
    }

    @Override
    public KnowledgeRebuildRunView startRebuild(boolean forceAll) {
        return RestClientInvoker.call(rest, HttpMethod.POST,
                "/internal/knowledge/rebuild/async?forceAll=" + forceAll,
                null, new ParameterizedTypeReference<>() {
                }, null);
    }

    @Override
    public KnowledgeRebuildRunView rebuildRun(String runToken) {
        String uri = UriComponentsBuilder.fromPath("/internal/knowledge/rebuild/runs/" + runToken)
                .build().encode().toUriString();
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<>() {
                }, null);
    }

    @Override
    public List<AiTaskEventView> rebuildEvents(String runToken, long cursor, int limit) {
        String uri = UriComponentsBuilder.fromPath("/internal/knowledge/rebuild/events")
                .queryParam("runToken", runToken)
                .queryParam("cursor", Math.max(0, cursor))
                .queryParam("limit", limit)
                .build().encode().toUriString();
        List<AiTaskEventView> rows = RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<>() {
                }, null);
        return rows == null ? List.of() : rows;
    }

    @Override
    public List<KnowledgeSearchHit> search(Long projectId, String query, String scene, Integer topK) {
        List<KnowledgeSearchHit> hits = RestClientInvoker.call(rest, HttpMethod.POST,
                "/internal/knowledge/search",
                new KnowledgeSearchParams(projectId, query, scene, topK),
                new ParameterizedTypeReference<>() {
                }, null);
        return hits == null ? List.of() : hits;
    }
}
