package com.sixbean.testpike.admin.repair.infrastructure.remote.client;

import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.repair.api.dto.ScriptRepairEventView;
import com.sixbean.testpike.admin.repair.api.dto.ScriptRepairView;
import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


@Component
public class RestScriptRepairClient implements ScriptRepairClient {

    private final RestClient rest;

    public RestScriptRepairClient(@Value("${core.base-url:http://localhost:8083}") String coreBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl);
    }

    @Override
    public PageView<ScriptRepairView> list(Long projectId, Long caseId, int page, int size) {
        String uri = UriComponentsBuilder.fromPath("/internal/script-repairs")
                .queryParam("projectId", projectId)
                .queryParam("caseId", caseId)
                .queryParam("page", page)
                .queryParam("size", size)
                .build(false).toUriString();
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<Response<PageView<ScriptRepairView>>>() {
                }, UserContext.currentUserId());
    }

    /**
     * Answer door. The operator rides the operator header from the logged-in
     * session (the body carries only the case and the chosen option), so the
     * core ledger row records who really answered.
     */
    @Override
    public Boolean answer(Long caseId, String answer) {
        Long operatorId = UserContext.currentUserId();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("caseId", caseId);
        body.put("answer", answer);
        body.put("operatorId", operatorId);
        return RestClientInvoker.call(rest, HttpMethod.POST, "/internal/script-repairs/answer",
                body, new ParameterizedTypeReference<Response<Boolean>>() {
                }, operatorId);
    }

    /**
     * Question-card window of one case's repair face. Same cursor replay
     * contract as every other process tail: the caller remembers the last
     * cursor it saw, replaying it returns the same next window.
     */
    @Override
    public List<ScriptRepairEventView> processEvents(Long caseId, long cursor, Integer limit) {
        String uri = UriComponentsBuilder.fromPath("/internal/script-repairs/cases/" + caseId + "/process-events")
                .queryParam("cursor", cursor)
                .queryParamIfPresent("limit", java.util.Optional.ofNullable(limit))
                .build(false).toUriString();
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<Response<List<ScriptRepairEventView>>>() {
                }, UserContext.currentUserId());
    }
}
