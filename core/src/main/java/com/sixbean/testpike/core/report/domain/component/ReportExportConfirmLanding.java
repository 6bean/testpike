package com.sixbean.testpike.core.report.domain.component;

import com.sixbean.testpike.core.mcp.domain.component.McpConfirmEnvelope;
import com.sixbean.testpike.core.mcp.domain.component.McpConfirmLandingHandler;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteDomains;
import com.sixbean.testpike.core.mcp.domain.component.McpToolWriteLandingCodec;
import com.sixbean.testpike.core.report.api.dto.ReportExportDraftPayload;
import com.sixbean.testpike.core.report.domain.service.ReportService;
import org.springframework.stereotype.Component;

/**
 * Landing seam for an accepted report.export draft: submits the export task through the
 * single export path with the frozen initiator identity and masking choice. The task row
 * is what the agent follows up on via report.export_status, so no second queueing route
 * is opened here.
 */
@Component
public class ReportExportConfirmLanding implements McpConfirmLandingHandler {

    private final McpToolWriteLandingCodec codec;
    private final ReportService reportService;

    public ReportExportConfirmLanding(McpToolWriteLandingCodec codec,
                                      ReportService reportService) {
        this.codec = codec;
        this.reportService = reportService;
    }

    @Override
    public String domain() {
        return McpToolWriteDomains.REPORT_EXPORT;
    }

    @Override
    public void land(McpConfirmEnvelope envelope) {
        ReportExportDraftPayload payload = codec.read(domain(), envelope.payloadJson(),
                ReportExportDraftPayload.class);
        reportService.export(payload.operatorId(), payload.projectId(),
                payload.reportType(), payload.masked());
    }
}
