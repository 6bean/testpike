package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.apitest.api.dto.ApiClosureRunDraftPayload;
import com.sixbean.testpike.core.apitest.api.dto.ClosureRunCreateInput;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunSetService;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import org.springframework.stereotype.Component;

/**
 * Landing seam that settles an accepted api.runset_closure_run draft through the one
 * dependency-closure launch door (the closure is computed by the service from the
 * collection graph, never supplied by the agent).
 */
@Component
public class ApiClosureRunConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final ApiRunSetService apiRunSetService;

    public ApiClosureRunConfirmLanding(McpToolWriteLandingCodec codec,
                                       ApiRunSetService apiRunSetService) {
        this.codec = codec;
        this.apiRunSetService = apiRunSetService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.API_RUNSET_CLOSURE_RUN;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        ApiClosureRunDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                ApiClosureRunDraftPayload.class);
        apiRunSetService.createClosureRun(payload.operatorId(), new ClosureRunCreateInput(
                payload.collectionId(), payload.envId(), payload.name(),
                payload.interruptionMode(), payload.requestId()));
    }
}
