package com.sixbean.testpike.core.help.infrastructure.remote.client;

import com.sixbean.testpike.common.client.RestClientInvoker;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.help.api.dto.HelpIntlTranslateRequest;
import com.sixbean.testpike.core.help.api.dto.HelpIntlTranslateResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * HTTP client for the synchronous help translation door exposed by
 * ai-service. One request covers every missing chapter of a domain, so the
 * read timeout must survive a full multi-chapter LLM batch: the global
 * large-model floor (800s, hot-tunable upward via the config key) is enforced
 * here — a smaller configured value is clamped back to the floor instead of
 * silently shortening the whole chain.
 */
@Component
public class RestAiServiceHelpIntlClient implements HelpIntlClient {

    /** Global floor for every large-model request hop (never tuned below this). */
    static final long MIN_READ_SECONDS = 800;

    private final RestClient rest;

    public RestAiServiceHelpIntlClient(
            @Value("${aiservice.base-url:http://localhost:18084}") String aiBaseUrl,
            @Value("${help.intl-completion.read-seconds:800}") long readSeconds) {
        this.rest = RestClientInvoker.defaultRestClient(aiBaseUrl,
                Duration.ofSeconds(Math.max(MIN_READ_SECONDS, readSeconds)));
    }

    @Override
    public HelpIntlTranslateResponse translate(HelpIntlTranslateRequest request) {
        return RestClientInvoker.call(rest, HttpMethod.POST,
                "/internal/help-intl/translate", request,
                new ParameterizedTypeReference<Response<HelpIntlTranslateResponse>>() {
                }, null);
    }
}
