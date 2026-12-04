package com.sixbean.testpike.aiservice.judge.api.controller;

import com.sixbean.testpike.aiservice.judge.api.dto.VariantExpandRequest;
import com.sixbean.testpike.aiservice.judge.api.dto.VariantStrategyView;
import com.sixbean.testpike.aiservice.judge.domain.service.VariantExpansionService;
import com.sixbean.testpike.aiservice.taskstream.domain.component.TaskProcessEvent;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Internal face of the variant-expansion door (admin bridges it; the batch
 * itself executes on the ai-service worker plane like the question-generation
 * leg). The submit answer is the generation-batch id, which doubles as the
 * run token of the tail window, so one value keys progress, replay and the
 * exact-batch rollback door.
 */
@RestController
@RequestMapping("/internal/judge/evalset")
public class VariantExpansionInternalController {

    private final VariantExpansionService variantExpansionService;

    public VariantExpansionInternalController(VariantExpansionService variantExpansionService) {
        this.variantExpansionService = variantExpansionService;
    }

    /** Submit face: validates inline and answers the accepted batch id. */
    @PostMapping("/variant-expand-submit")
    public Response<String> submit(@RequestBody VariantExpandRequest request) {
        return Response.builderSuccess(variantExpansionService.submit(request));
    }

    /** Cursor window of one batch's process events, replay-idempotent by row id. */
    @GetMapping("/variant-expand-events")
    public Response<List<TaskProcessEvent>> events(
            @RequestParam("batchId") String batchId,
            @RequestParam(value = "cursor", defaultValue = "0") long cursor,
            @RequestParam(value = "limit", defaultValue = "50") int limit) {
        return Response.builderSuccess(variantExpansionService.events(batchId, cursor, limit));
    }

    /** Strategy catalog read port: every registered row with its live switch state. */
    @GetMapping("/variant-strategies")
    public Response<List<VariantStrategyView>> strategies() {
        return Response.builderSuccess(variantExpansionService.strategies());
    }
}
