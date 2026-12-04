package com.sixbean.testpike.aiservice.llm.api.controller;

import com.sixbean.testpike.aiservice.llm.api.dto.LlmProbeRequest;
import com.sixbean.testpike.aiservice.llm.api.dto.LlmProbeResult;
import com.sixbean.testpike.aiservice.llm.domain.component.LlmProbeService;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal probe face (ai-service serves only internal callers): runs one
 * draft model config against its provider and returns the typed receipt.
 * Read-only by construction — nothing is persisted, no version row, no
 * ledger write; the human confirmation gates of the write chain stay
 * untouched because this endpoint has no write path at all.
 */
@RestController
@RequestMapping("/internal/llm-probe")
public class LlmProbeInternalController {

    private final LlmProbeService probeService;

    public LlmProbeInternalController(LlmProbeService probeService) {
        this.probeService = probeService;
    }

    /** Trial-runs the draft config and reports stages, sample or typed failure. */
    @PostMapping("/run")
    public Response<LlmProbeResult> run(@RequestBody LlmProbeRequest request) {
        return Response.builderSuccess(probeService.probe(request));
    }
}
