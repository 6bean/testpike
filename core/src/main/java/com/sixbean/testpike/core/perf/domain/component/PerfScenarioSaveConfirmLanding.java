package com.sixbean.testpike.core.perf.domain.component;

import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import com.sixbean.testpike.core.perf.api.dto.PerfScenarioDraftPayload;
import com.sixbean.testpike.core.perf.api.dto.PerfScenarioInput;
import com.sixbean.testpike.core.perf.domain.service.PerfScenarioService;
import org.springframework.stereotype.Component;

/**
 * Landing seam that settles an accepted perf.scenario_save draft through the single
 * scenario create service. Knobs outside the catalogued write (driver limit, row
 * allocation, scheduling, CUSTOM scripts) stay null on purpose — the channel promises
 * only what the registered capability describes.
 */
@Component
public class PerfScenarioSaveConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final PerfScenarioService scenarioService;

    public PerfScenarioSaveConfirmLanding(McpToolWriteLandingCodec codec,
                                          PerfScenarioService scenarioService) {
        this.codec = codec;
        this.scenarioService = scenarioService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.PERF_SCENARIO_SAVE;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        PerfScenarioDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                PerfScenarioDraftPayload.class);
        scenarioService.create(payload.projectId(), new PerfScenarioInput(
                payload.name(), payload.envId(), payload.pressureModel(),
                payload.pressureConfig(), payload.loginStrategy(), null, payload.steps(),
                payload.slaJson(), payload.isolationMode(), payload.datasetId(),
                null, null, null, null, null, null, payload.engine()));
    }
}
