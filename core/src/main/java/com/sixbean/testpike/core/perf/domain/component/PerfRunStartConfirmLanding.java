package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import com.sixbean.testpike.core.perf.api.dto.PerfRunStartDraftPayload;
import com.sixbean.testpike.core.perf.domain.service.PerfRunService;
import org.springframework.stereotype.Component;

/**
 * Landing seam that settles an accepted perf.run_start draft through the single launch
 * chain: the load gate decides there whether the run starts directly or waits for a
 * human approval, so this channel can never bypass the production-change door.
 */
@Component
public class PerfRunStartConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final PerfRunService runService;

    public PerfRunStartConfirmLanding(McpToolWriteLandingCodec codec, PerfRunService runService) {
        this.codec = codec;
        this.runService = runService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.PERF_RUN_START;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        PerfRunStartDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                PerfRunStartDraftPayload.class);
        runService.launch(payload.projectId(), payload.scenarioId(), payload.envId(),
                payload.operatorId());
    }
}
