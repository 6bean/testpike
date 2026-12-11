package com.sixbean.testpike.core.batch.domain.component;

import com.sixbean.testpike.core.batch.api.dto.BatchDraftPayload;
import com.sixbean.testpike.core.batch.domain.service.BatchService;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import org.springframework.stereotype.Component;

/**
 * Landing seam for an accepted exec.resume draft; version pinning behaves exactly as
 * the pause channel (unpinned = current version under the row lock, pinned = replay the
 * frozen expected version and let core refuse a stale revision).
 */
@Component
public class BatchResumeConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final BatchService batchService;

    public BatchResumeConfirmLanding(McpToolWriteLandingCodec codec, BatchService batchService) {
        this.codec = codec;
        this.batchService = batchService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.EXEC_RESUME;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        BatchDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                BatchDraftPayload.class);
        if (payload.expectedVersion() == null) {
            batchService.resume(payload.operatorId(), payload.batchId());
        } else {
            batchService.resume(payload.operatorId(), payload.batchId(),
                    payload.expectedVersion());
        }
    }
}
