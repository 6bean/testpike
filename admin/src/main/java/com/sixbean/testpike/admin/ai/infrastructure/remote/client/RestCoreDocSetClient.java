package com.sixbean.testpike.admin.ai.infrastructure.remote.client;

import com.sixbean.testpike.admin.ai.api.dto.DocSetInfoView;
import com.sixbean.testpike.admin.ai.api.dto.DocumentInfoView;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * HTTP leg from the admin bridge to the core internal document-set doors.
 * Free-text query values (name/note) are url-encoded so Chinese bundle names
 * survive the trip; write bodies go as JSON lists, matching the core
 * controller signatures one-for-one.
 */
@Component
public class RestCoreDocSetClient implements CoreDocSetClient {

    private final RestClient rest;

    public RestCoreDocSetClient(
            @Value("${core.base-url:http://localhost:8083}") String coreBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl);
    }

    private static String enc(String value) {
        return value == null ? "" : URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @Override
    public DocSetInfoView create(long projectId, String name, String note) {
        String uri = "/internal/doc-sets?projectId=" + projectId
                + "&name=" + enc(name)
                + (note == null ? "" : "&note=" + enc(note));
        return RestClientInvoker.call(rest, HttpMethod.POST, uri, null,
                new ParameterizedTypeReference<Response<DocSetInfoView>>() {
                }, UserContext.currentUserId());
    }

    @Override
    public PageView<DocSetInfoView> list(long projectId, int page, int size) {
        String uri = "/internal/doc-sets?projectId=" + projectId + "&page=" + page + "&size=" + size;
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<Response<PageView<DocSetInfoView>>>() {
                }, UserContext.currentUserId());
    }

    @Override
    public DocSetInfoView get(long id) {
        return RestClientInvoker.call(rest, HttpMethod.GET, "/internal/doc-sets/" + id, null,
                new ParameterizedTypeReference<Response<DocSetInfoView>>() {
                }, UserContext.currentUserId());
    }

    @Override
    public DocSetInfoView rename(long id, String name, String note) {
        String uri = "/internal/doc-sets/" + id + "?name=" + enc(name)
                + (note == null ? "" : "&note=" + enc(note));
        return RestClientInvoker.call(rest, HttpMethod.PATCH, uri, null,
                new ParameterizedTypeReference<Response<DocSetInfoView>>() {
                }, UserContext.currentUserId());
    }

    @Override
    public void delete(long id) {
        RestClientInvoker.call(rest, HttpMethod.DELETE, "/internal/doc-sets/" + id, null,
                new ParameterizedTypeReference<Response<Void>>() {
                }, UserContext.currentUserId());
    }

    @Override
    public Map<String, Integer> assign(long id, List<Long> documentIds) {
        return RestClientInvoker.call(rest, HttpMethod.POST,
                "/internal/doc-sets/" + id + "/assign", documentIds,
                new ParameterizedTypeReference<Response<Map<String, Integer>>>() {
                }, UserContext.currentUserId());
    }

    @Override
    public Map<String, Integer> unassign(long projectId, List<Long> documentIds) {
        return RestClientInvoker.call(rest, HttpMethod.POST,
                "/internal/doc-sets/unassign?projectId=" + projectId, documentIds,
                new ParameterizedTypeReference<Response<Map<String, Integer>>>() {
                }, UserContext.currentUserId());
    }

    @Override
    public DocumentInfoView extract(long id, String modelHint) {
        String uri = "/internal/doc-sets/" + id + "/extract"
                + (modelHint == null ? "" : "?modelHint=" + enc(modelHint));
        return RestClientInvoker.call(rest, HttpMethod.POST, uri, null,
                new ParameterizedTypeReference<Response<DocumentInfoView>>() {
                }, UserContext.currentUserId());
    }
}
