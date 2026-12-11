package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.apitest.api.dto.ApiRunDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.RunCreateInput;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunService;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import org.springframework.stereotype.Component;

/**
 * Landing seam that settles an accepted api.run_now draft through the single run
 * create path — the same door the interface desk uses for an immediate test, so no
 * second execution route is opened for conversation writes.
 */
@Component
public class ApiRunNowConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final ApiRunService apiRunService;

    public ApiRunNowConfirmLanding(McpToolWriteLandingCodec codec, ApiRunService apiRunService) {
        this.codec = codec;
        this.apiRunService = apiRunService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.API_RUN_NOW;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        ApiRunDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                ApiRunDraftPayload.class);
        apiRunService.create(payload.operatorId(),
                new RunCreateInput(payload.requestId(), payload.envId()));
    }
}
