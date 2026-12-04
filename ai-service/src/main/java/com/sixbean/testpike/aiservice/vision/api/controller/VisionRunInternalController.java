package com.sixbean.testpike.aiservice.vision.api.controller;

import com.sixbean.testpike.aiservice.vision.api.dto.VisionRerunReceipt;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunFinishRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunOpenRequest;
import com.sixbean.testpike.aiservice.vision.api.dto.VisionRunView;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionFeatureRegistry;
import com.sixbean.testpike.aiservice.vision.domain.component.VisionRunLedger;
import com.sixbean.testpike.aiservice.vision.domain.service.VisionRunService;
import com.sixbean.testpike.common.clientobject.Response;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Internal door of the vision ledger. The admin bridge and the drawer read the
 * face registry, list and open runs, and ask how a run can be re-run; refusals
 * carry the reason key and the values it names, never a plain error string.
 */
@RestController
@RequestMapping("/internal/vision")
public class VisionRunInternalController {

    private static final String CODE_REFUSED = "409";
    private static final String CODE_MISSING = "404";
    private static final String CODE_BAD_REQUEST = "400";

    private final VisionRunService visionRunService;

    public VisionRunInternalController(VisionRunService visionRunService) {
        this.visionRunService = visionRunService;
    }

    /** Registry rows of the seven faces: target kind, prompt family and re-run state. */
    @GetMapping("/features")
    public Response<List<Map<String, Object>>> features() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (VisionFeatureRegistry.FeatureSpec spec : visionRunService.faces()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("feature", spec.token());
            row.put("targetType", spec.targetType());
            row.put("promptFamily", spec.promptFamily());
            row.put("rerunnable", spec.rerunnable());
            row.put("rerunMode", spec.rerunMode().name().toLowerCase(Locale.ROOT));
            row.put("doorOrReasonKey", spec.rerunDoor());
            rows.add(row);
        }
        return Response.builderSuccess(rows);
    }

    /** Ledger rows, newest first; every filter is optional. */
    @GetMapping("/runs")
    public Response<List<VisionRunView>> list(@RequestParam(required = false) String feature,
                                              @RequestParam(required = false) String targetType,
                                              @RequestParam(required = false) String targetId,
                                              @RequestParam(defaultValue = "20") int limit) {
        return Response.builderSuccess(visionRunService.list(feature, targetType, targetId, limit));
    }

    /** One ledger row. */
    @GetMapping("/runs/{runId}")
    public Response<VisionRunView> one(@PathVariable long runId) {
        return visionRunService.findById(runId)
                .map(Response::<VisionRunView>builderSuccess)
                .orElseGet(() -> Response.builderFail(CODE_MISSING,
                        "vision run " + runId + " does not exist; open the ledger drawer to list the runs kept for this page",
                        VisionRunService.KEY_RUN_MISSING, new Object[]{runId}));
    }

    /** Book a run; a refused booking answers the reason key it was refused with. */
    @PostMapping("/runs")
    public Response<VisionRunView> open(@RequestBody VisionRunOpenRequest request) {
        VisionRunView view = visionRunService.open(request);
        if (view.refused()) {
            return Response.builderFail(CODE_REFUSED, view.errorText(), view.errorKey(),
                    new Object[]{view.targetType(), view.targetId()});
        }
        return Response.builderSuccess(view);
    }

    /** Seal a running row; a sealed row keeps its first terminal state. */
    @PostMapping("/runs/{runId}/finish")
    public Response<VisionRunView> finish(@PathVariable long runId,
                                          @RequestBody VisionRunFinishRequest request) {
        VisionRunView view = visionRunService.finish(runId, request);
        if (view.refused()) {
            return Response.builderFail(CODE_REFUSED, view.errorText(), view.errorKey(),
                    new Object[]{runId});
        }
        return Response.builderSuccess(view);
    }

    /** How this row can be re-run: the existing door token, or the reason key that says why not. */
    @PostMapping("/runs/{runId}/rerun")
    public Response<VisionRerunReceipt> rerun(@PathVariable long runId) {
        // A face that cannot rebuild its request is an answer, not a failure: the
        // receipt carries the reason key so the caller shows it and opens no run.
        return Response.builderSuccess(visionRunService.rerun(runId));
    }

    /** Retention sweep driven by the shared cleanup scheduler; days come from its config key. */
    @PostMapping("/runs/expire")
    public Response<Integer> expire(@RequestParam int days) {
        if (days <= 0) {
            return Response.builderFail(CODE_BAD_REQUEST,
                    "retention days must be greater than zero, got " + days
                            + "; consequence=no ledger row is removed");
        }
        Instant cutoff = Instant.now().minus(days, ChronoUnit.DAYS);
        return Response.builderSuccess(visionRunService.expireBefore(cutoff));
    }

    /** Status tokens the ledger uses, so a bridge does not hard-code them. */
    @GetMapping("/statuses")
    public Response<Map<String, String>> statuses() {
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("running", VisionRunLedger.STATUS_RUNNING);
        tokens.put("succeeded", VisionRunLedger.STATUS_SUCCEEDED);
        tokens.put("failed", VisionRunLedger.STATUS_FAILED);
        tokens.put("refused", VisionRunLedger.STATUS_REFUSED);
        return Response.builderSuccess(tokens);
    }
}
