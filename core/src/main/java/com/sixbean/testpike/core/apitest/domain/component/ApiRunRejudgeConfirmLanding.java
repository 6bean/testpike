package com.sixbean.testpike.core.apitest.domain.component;

import com.sixbean.testpike.core.apitest.api.dto.ApiRejudgeDraftPayload;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunService;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import org.springframework.stereotype.Component;

/**
 * Landing seam that settles an accepted api.run_rejudge draft through the single
 * offline re-judge path: verdict recomputation from the recorded exchange, the
 * request is never re-dispatched.
 */
@Component
public class ApiRunRejudgeConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final ApiRunService apiRunService;

    public ApiRunRejudgeConfirmLanding(McpToolWriteLandingCodec codec, ApiRunService apiRunService) {
        this.codec = codec;
        this.apiRunService = apiRunService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.API_RUN_REJUDGE;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        ApiRejudgeDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                ApiRejudgeDraftPayload.class);
        apiRunService.rejudge(payload.operatorId(), payload.runId(), payload.assertionsJson());
    }
}
