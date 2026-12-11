package com.sixbean.testpike.core.knowledge.infrastructure.remote.client;

import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ai-service knowledge search door RestClient implementation.
 *
 * <p>Transport shape: the hop is a POST with a JSON body because the ai-service door takes its
 * query as a {@code KnowledgeSearchRequest} payload; the core-side door the agent sees is a GET
 * (a lookup that changes nothing), and this client is the only place that knows the difference.
 *
 * <p>Read budget is 820s: this hop pays an embedding model call before the vector lookup, so it
 * belongs to the model-request chain and must stay at or above the 800s per-hop floor — a smaller
 * cap on one hop disables the whole chain. The value is hot-reloadable per installation
 * ({@code ai.knowledge.search-read-timeout-seconds}).
 *
 * <p>An unreachable or timed-out ai-service is translated here, where the applied address and the
 * configuration key are both known, so the refusal names the dependency, the exact endpoint and
 * the file entry to check (a bare transport exception tells the caller nothing actionable).
 */
@Component
public class RestAiServiceKnowledgeClient implements AiServiceKnowledgeClient {

    /** Configuration key that carries the ai-service base address in the installation file. */
    public static final String BASE_URL_KEY = "AISERVICE_BASE_URL";

    private static final String SEARCH_PATH = "/internal/knowledge/search";

    private final RestClient rest;
    private final String baseUrl;

    public RestAiServiceKnowledgeClient(
            @Value("${aiservice.base-url:http://localhost:18084}") String aiBaseUrl,
            @Value("${ai.knowledge.search-read-timeout-seconds:820}") long readTimeoutSeconds) {
        this.baseUrl = aiBaseUrl.endsWith("/")
                ? aiBaseUrl.substring(0, aiBaseUrl.length() - 1) : aiBaseUrl;
        this.rest = RestClientInvoker.defaultRestClient(this.baseUrl,
                Duration.ofSeconds(readTimeoutSeconds));
    }

    @Override
    public List<Map<String, Object>> search(Long projectId, String query, String scene, Integer topK,
                                            Long taskId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("projectId", projectId);
        payload.put("query", query);
        if (scene != null) {
            payload.put("scene", scene);
        }
        if (topK != null) {
            payload.put("topK", topK);
        }
        if (taskId != null) {
            payload.put("taskId", taskId);
        }
        try {
            return RestClientInvoker.call(rest, HttpMethod.POST, SEARCH_PATH, payload,
                    new ParameterizedTypeReference<>() {
                    }, null);
        } catch (RestClientException transportFailure) {
            throw new ServiceException(endpointUnreachableText(transportFailure),
                    BizErrorCode.INTERNAL_ERROR);
        }
    }

    /**
     * Three elements in one sentence: what failed (the dependency and its transport cause), which
     * endpoint was tried, and where to look ({@code AISERVICE_BASE_URL} in the installation file).
     */
    String endpointUnreachableText(RestClientException failure) {
        Throwable cause = failure.getMostSpecificCause();
        String reason = cause.getMessage() == null || cause.getMessage().isBlank()
                ? cause.getClass().getSimpleName() : cause.getMessage();
        return "知识检索没有得到应答：连接 ai-service 失败（" // no-cjk-keep: user-facing refusal text
                + reason + "）。请确认 ai-service 服务已启动，并检查安装配置项 " // no-cjk-keep: user-facing refusal text
                + BASE_URL_KEY + " 指向的地址与端口是否正确（当前为 " + baseUrl + SEARCH_PATH + "）。"; // no-cjk-keep: user-facing refusal text
    }
}
