package com.sixbean.testpike.admin.aichat.infrastructure.remote.client;

import com.sixbean.testpike.admin.aichat.api.dto.ChatDocView;
import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * RestClient implementation of the dialog document upload bridge
 * .
 * <p>Bytes pass through untouched and the part keeps the browser's original
 * declared content type — hard-coding octet-stream would trip core's
 * declared-vs-magic gate on genuine documents. Every business gate stays
 * single-sourced in core.
 */
@Component
public class RestCoreChatDocClient implements CoreChatDocClient {

    private final RestClient rest;

    public RestCoreChatDocClient(@Value("${core.base-url:http://localhost:8083}") String coreBaseUrl) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl);
    }

    @Override
    public ChatDocView uploadChatDoc(long projectId, String filename,
                                     String contentType, byte[] content) {
        MultipartBodyBuilder body = new MultipartBodyBuilder();
        MediaType partType = contentType == null || contentType.isBlank()
                ? MediaType.APPLICATION_OCTET_STREAM
                : MediaType.parseMediaType(contentType);
        body.part("file", content, partType).filename(filename);
        return RestClientInvoker.callMultipart(rest,
                "/internal/ai-chat/docs?projectId=" + projectId, body,
                new ParameterizedTypeReference<>() {
                }, null);
    }
}
