package com.sixbean.testpike.core.reportcenter.domain.component;

import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportCenterDraftPayload;
import com.sixbean.testpike.core.reportcenter.api.dto.ReportGenerateInput;
import com.sixbean.testpike.core.reportcenter.domain.service.ReportCenterService;
import org.springframework.stereotype.Component;

/**
 * Landing seam for an accepted report.center_generate draft. The generate service owns
 * the row-visibility rule (global/program scopes stay administrator-only), so landing
 * simply replays the frozen initiator and shape through that single path — the draft
 * door never bypasses the ownership tier.
 */
@Component
public class ReportCenterGenerateConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final ReportCenterService reportCenterService;

    public ReportCenterGenerateConfirmLanding(McpToolWriteLandingCodec codec,
                                              ReportCenterService reportCenterService) {
        this.codec = codec;
        this.reportCenterService = reportCenterService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.REPORT_CENTER_GENERATE;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        ReportCenterDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                ReportCenterDraftPayload.class);
        reportCenterService.generate(payload.operatorId(), new ReportGenerateInput(
                payload.reportType(), payload.scopeType(), payload.scopeId(),
                payload.periodStart(), payload.periodEnd()));
    }
}
