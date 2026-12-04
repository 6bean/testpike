package com.sixbean.testpike.admin.apitest.infrastructure.remote.client;

import com.sixbean.testpike.admin.apitest.api.dto.ApiRunEventsPage;
import com.sixbean.testpike.admin.apitest.api.dto.ApiRunExchangeView;
import com.sixbean.testpike.admin.apitest.api.dto.DraftRunCreateRequest;
import com.sixbean.testpike.admin.apitest.api.dto.RejudgeRunRequest;
import com.sixbean.testpike.admin.apitest.api.dto.ResponseCompareView;
import com.sixbean.testpike.admin.apitest.api.dto.RunCreateRequest;
import com.sixbean.testpike.admin.apitest.api.dto.RunPreviewView;
import com.sixbean.testpike.admin.apitest.api.dto.RunView;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.client.RestClientInvoker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;


@Component
public class RestCoreApiRunClient implements CoreApiRunClient {

    private static final String BASE = "/internal/apitest/runs";

    private final RestClient rest;

    public RestCoreApiRunClient(@Value("${core.base-url:http://localhost:8083}") String coreBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl);
    }

    @Override
    public RunView createRun(RunCreateRequest request) {
        return call(HttpMethod.POST, BASE, request,
                new ParameterizedTypeReference<Response<RunView>>() {
                });
    }

    @Override
    public RunView createDraftRun(DraftRunCreateRequest request) {
        return call(HttpMethod.POST, BASE + "/draft", request,
                new ParameterizedTypeReference<Response<RunView>>() {
                });
    }

    @Override
    public RunPreviewView previewDraftRun(DraftRunCreateRequest request) {
        return call(HttpMethod.POST, BASE + "/preview-draft", request,
                new ParameterizedTypeReference<Response<RunPreviewView>>() {
                });
    }

    @Override
    public RunView getRun(long id) {
        return call(HttpMethod.GET, BASE + "/" + id, null,
                new ParameterizedTypeReference<Response<RunView>>() {
                });
    }

    @Override
    public List<RunView> listRunsByRequest(long requestId) {
        return call(HttpMethod.GET, BASE + "?requestId=" + requestId, null,
                new ParameterizedTypeReference<Response<List<RunView>>>() {
                });
    }

    @Override
    public ResponseCompareView compareRuns(long leftRunId, long rightRunId) {
        return call(HttpMethod.GET, BASE + "/compare?left=" + leftRunId + "&right=" + rightRunId,
                null, new ParameterizedTypeReference<Response<ResponseCompareView>>() {
                });
    }

    @Override
    public ApiRunExchangeView exchangeRun(long id) {
        return call(HttpMethod.GET, BASE + "/" + id + "/exchange", null,
                new ParameterizedTypeReference<Response<ApiRunExchangeView>>() {
                });
    }

    /**
     * Offline re-judge hop. The body keeps the core wire shape; a null payload
     * is still an object with a null field, so core maps it to its own named
     * refusal instead of a deserialization error.
     */
    @Override
    public RunView rejudgeRun(long id, String assertionsJson) {
        return call(HttpMethod.POST, BASE + "/" + id + "/rejudge",
                new RejudgeRunRequest(assertionsJson),
                new ParameterizedTypeReference<Response<RunView>>() {
                });
    }

    /**
     * Run tail window read door . A null limit is not sent — the core window
     * reader then defers to the hot key ai.stream.chunk-size (same two-door
     * posture as the steps and survey tails, no default claim here).
     */
    @Override
    public ApiRunEventsPage runProcessEvents(long id, long cursor, Integer limit) {
        UriComponentsBuilder uri = UriComponentsBuilder
                .fromPath(BASE + "/" + id + "/process-events")
                .queryParam("cursor", cursor);
        if (limit != null) {
            uri.queryParam("limit", limit);
        }
        return call(HttpMethod.GET, uri.build().encode().toUriString(), null,
                new ParameterizedTypeReference<Response<ApiRunEventsPage>>() {
                });
    }

    @Override
    public void deleteRun(long id) {
        call(HttpMethod.DELETE, BASE + "/" + id, null,
                new ParameterizedTypeReference<Response<Void>>() {
                });
    }

    @Override
    public void clearRuns(long requestId) {
        call(HttpMethod.DELETE, BASE + "?requestId=" + requestId, null,
                new ParameterizedTypeReference<Response<Void>>() {
                });
    }

    private <T> T call(HttpMethod method, String uri, Object body,
                       ParameterizedTypeReference<Response<T>> type) {
        return RestClientInvoker.call(rest, method, uri, body, type, UserContext.currentUserId());
    }
}
