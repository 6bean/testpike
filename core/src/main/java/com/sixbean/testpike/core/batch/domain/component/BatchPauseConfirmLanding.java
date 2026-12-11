package com.sixbean.testpike.core.batch.domain.component;

import com.sixbean.testpike.core.batch.api.dto.BatchDraftPayload;
import com.sixbean.testpike.core.batch.domain.service.BatchService;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import org.springframework.stereotype.Component;

/**
 * Landing seam for an accepted exec.pause draft. An unpinned draft settles through the
 * version-free overload (core reads the current version under the row lock); a pinned
 * draft replays the frozen expected version so a batch that moved after drafting still
 * hits the core conflict refusal instead of pausing the wrong revision.
 */
@Component
public class BatchPauseConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final BatchService batchService;

    public BatchPauseConfirmLanding(McpToolWriteLandingCodec codec, BatchService batchService) {
        this.codec = codec;
        this.batchService = batchService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.EXEC_PAUSE;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        BatchDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                BatchDraftPayload.class);
        if (payload.expectedVersion() == null) {
            batchService.pause(payload.operatorId(), payload.batchId());
        } else {
            batchService.pause(payload.operatorId(), payload.batchId(),
                    payload.expectedVersion());
        }
    }
}
