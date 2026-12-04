package com.sixbean.testpike.admin.vision.api.controller;

import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.admin.vision.api.dto.VisionFeatureView;
import com.sixbean.testpike.admin.vision.api.dto.VisionRerunReceiptView;
import com.sixbean.testpike.admin.vision.api.dto.VisionRunView;
import com.sixbean.testpike.admin.vision.infrastructure.remote.client.VisionAiClient;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Vision analysis ledger facade (comparison-window drawer).
 * <p>Three read doors and one re-run door over the ai-service ledger: the face
 * registry tells which of the seven vision faces exist and whether each can be
 * re-run, the run list and single row feed the drawer, and the re-run answer
 * names either the existing door to walk or the reason key that says why the
 * face has none. The bridge composes and forwards only — booking, sealing and
 * the same-target concurrency guard stay single-source in ai-service, and a
 * refusal keeps its own code and reason key so the drawer shows the real
 * reason (no second judgement, no generic error string invented here).
 */
@RestController
@RequestMapping("/api/v1/vision")
public class VisionRunController {

    private final VisionAiClient visionClient;

    public VisionRunController(VisionAiClient visionClient) {
        this.visionClient = visionClient;
    }

    /** Registry rows of the seven faces (drawer header: what can be re-run). */
    @RequirePermission("perm:document:vision-run:view")
    @GetMapping("/features")
    public Response<List<VisionFeatureView>> features() {
        return Response.builderSuccess(visionClient.features());
    }

    /** Ledger rows newest first; filters by face and business target. */
    @RequirePermission("perm:document:vision-run:view")
    @GetMapping("/runs")
    public Response<List<VisionRunView>> runs(
            @RequestParam(required = false) String feature,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String targetId,
            @RequestParam(defaultValue = "20") int limit) {
        return Response.builderSuccess(visionClient.runs(feature, targetType, targetId, limit));
    }

    /** One ledger row (drawer row expansion: output text, OCR, tokens). */
    @RequirePermission("perm:document:vision-run:view")
    @GetMapping("/runs/{runId}")
    public Response<VisionRunView> one(@PathVariable long runId) {
        return Response.builderSuccess(visionClient.one(runId));
    }

    /** Ask how this row can be re-run; the answer is a door token or a reason key. */
    @RequirePermission("perm:document:vision-run:rerun")
    @PostMapping("/runs/{runId}/rerun")
    public Response<VisionRerunReceiptView> rerun(@PathVariable long runId) {
        return Response.builderSuccess(visionClient.rerun(runId));
    }
}
