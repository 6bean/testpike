package com.sixbean.testpike.core.batch.domain.component;

import com.sixbean.testpike.core.batch.api.dto.BatchDraftPayload;
import com.sixbean.testpike.core.batch.domain.service.BatchService;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import org.springframework.stereotype.Component;

/**
 * Landing seam that settles an accepted exec.start draft through the single batch
 * start path. The batch write keeps the draft initiator's identity frozen inside the
 * payload; the confirmation audit row keeps the confirmer's (same identity split as
 * the script write-back precedent).
 */
@Component
public class BatchStartConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final BatchService batchService;

    public BatchStartConfirmLanding(McpToolWriteLandingCodec codec, BatchService batchService) {
        this.codec = codec;
        this.batchService = batchService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.EXEC_START;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        BatchDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                BatchDraftPayload.class);
        batchService.start(payload.operatorId(), payload.batchId(),
                payload.envOverrides(), payload.changedRefs());
    }
}
