package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.apitest.api.dto.ApiRequestDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.RequestSaveInput;
import com.sixbean.testpike.core.apitest.domain.service.ApiRequestService;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import org.springframework.stereotype.Component;

/**
 * Landing seam that settles an accepted api.request_save draft through the single
 * request create service (same save gates as the page: SSRF refusal, assertion-group
 * validation). The write keeps the draft initiator's identity frozen inside the
 * payload; the confirmation audit row keeps the confirmer's.
 */
@Component
public class ApiRequestSaveConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final ApiRequestService apiRequestService;

    public ApiRequestSaveConfirmLanding(McpToolWriteLandingCodec codec,
                                        ApiRequestService apiRequestService) {
        this.codec = codec;
        this.apiRequestService = apiRequestService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.API_REQUEST_SAVE;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        ApiRequestDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                ApiRequestDraftPayload.class);
        apiRequestService.create(payload.operatorId(), new RequestSaveInput(
                payload.collectionId(), payload.name(), payload.method(), payload.urlPath(),
                payload.headersJson(), payload.bodyText(), payload.authJson(),
                payload.assertionsJson(), payload.preconditionJson(), payload.loopJson(),
                payload.protocol()));
    }
}
