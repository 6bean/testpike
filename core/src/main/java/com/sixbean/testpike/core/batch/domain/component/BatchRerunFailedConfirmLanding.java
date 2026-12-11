package com.sixbean.testpike.core.batch.domain.component;

import com.sixbean.testpike.core.batch.api.dto.BatchDraftPayload;
import com.sixbean.testpike.core.batch.domain.service.BatchService;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import org.springframework.stereotype.Component;

/**
 * Landing seam for an accepted exec.rerun_failed draft: replays the frozen initiator
 * against the single rerun path, whose state-machine guard still refuses a batch that
 * left partial-failed/done between drafting and confirming.
 */
@Component
public class BatchRerunFailedConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final BatchService batchService;

    public BatchRerunFailedConfirmLanding(McpToolWriteLandingCodec codec,
                                          BatchService batchService) {
        this.codec = codec;
        this.batchService = batchService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.EXEC_RERUN_FAILED;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        BatchDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                BatchDraftPayload.class);
        batchService.rerunFailed(payload.operatorId(), payload.batchId());
    }
}
