package com.sixbean.testpike.admin.help.infrastructure.remote.client;

import com.sixbean.testpike.admin.help.api.dto.HelpDocView;
import com.sixbean.testpike.common.client.RestClientInvoker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.List;


@Component
public class RestCoreHelpClient implements CoreHelpClient {

    private final RestClient rest;

    /**
     * The language-completion hop runs a multi-chapter LLM translation inline, so
     * the shared 30s internal default is shorter than the worst-case generation
     * and cold first visits died as read timeouts while the core side kept
     * writing. The read timeout is a shipped-default config key (R56 floor 800s,
     * hot-updatable via CORE_HELP_READ_TIMEOUT_SECONDS).
     */
    public RestCoreHelpClient(@Value("${core.base-url:http://localhost:8083}") String coreBaseUrl,
                              @Value("${core.help-read-timeout-seconds:820}") long helpReadTimeoutSeconds) {
        this.rest = RestClientInvoker.defaultRestClient(coreBaseUrl,
                Duration.ofSeconds(Math.max(helpReadTimeoutSeconds, 1)));
    }

    @Override
    public List<HelpDocView> list(String lang) {
        String uri = UriComponentsBuilder.fromPath("/internal/help/docs")
                .queryParam("lang", lang == null ? "" : lang)
                .build().encode().toUriString();
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<>() {
                }, null);
    }

    @Override
    public List<HelpDocView> detail(String domainCode, String lang) {
        String uri = UriComponentsBuilder.fromPath("/internal/help/docs")
                .pathSegment(domainCode == null ? "" : domainCode)
                .queryParam("lang", lang == null ? "" : lang)
                .build().encode().toUriString();
        return RestClientInvoker.call(rest, HttpMethod.GET, uri, null,
                new ParameterizedTypeReference<>() {
                }, null);
    }
}
