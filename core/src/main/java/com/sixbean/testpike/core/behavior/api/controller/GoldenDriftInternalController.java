package com.sixbean.testpike.core.behavior.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.behavior.api.dto.GoldenComparisonInput;
import com.sixbean.testpike.core.behavior.api.dto.GoldenDriftPageView;
import com.sixbean.testpike.core.behavior.api.dto.GoldenDriftVerdict;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackBuildInput;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackPageView;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPackSummary;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineVerdictInput;
import com.sixbean.testpike.core.behavior.api.dto.GoldenPipelineWatchView;
import com.sixbean.testpike.core.behavior.domain.component.GoldenDriftGate;
import com.sixbean.testpike.core.behavior.domain.component.GoldenPackLedger;
import com.sixbean.testpike.core.behavior.domain.component.GoldenPipelineChangeWatch;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal surface of the golden-set drift gate .
 * The read endpoint exposes the newest replay verdict of a candidate template
 * version (the promotion refusal on the D4 endpoint quotes the same row); the
 * record endpoint lets the replay pipeline land a verdict after it has pushed
 * the domain's golden pack through both versions on one model. Recording an
 * evaluation result is data, not a template status change — the human-only
 * promotion path stays untouched (write gate red line conserved).
 */
@RestController
@RequestMapping("/internal/behavior/golden-drift")
public class GoldenDriftInternalController {

    private final GoldenDriftGate gate;
    private final GoldenPackLedger packLedger;
    private final GoldenPipelineChangeWatch pipelineWatch;

    public GoldenDriftInternalController(GoldenDriftGate gate, GoldenPackLedger packLedger,
                                         GoldenPipelineChangeWatch pipelineWatch) {
        this.gate = gate;
        this.packLedger = packLedger;
        this.pipelineWatch = pipelineWatch;
    }

    /** Newest verdict for one candidate version (NULL data = never replayed). */
    @GetMapping("/latest")
    public Response<GoldenDriftVerdict> latest(@RequestParam String domain,
                                               @RequestParam long candidateVersionId) {
        return Response.builderSuccess(gate.latestVerdict(domain, candidateVersionId));
    }

    /**
 * Paged route-axis ledger : every model-route replay
 * newest-first; all three filters optional so the dashboard can pull one
 * family, one switch side, or the whole ledger through the same read.
 */
    @GetMapping("/route-verdicts")
    public Response<GoldenDriftPageView> routeVerdicts(
            @RequestParam(value = "domain", required = false) String domain,
            @RequestParam(value = "controlRef", required = false) String controlRef,
            @RequestParam(value = "candidateRef", required = false) String candidateRef,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "pageSize", defaultValue = "50") int pageSize) {
        return Response.builderSuccess(gate.routeVerdictsPage(domain, controlRef, candidateRef, page, pageSize));
    }

    /** Records one golden replay comparison; the drift rate is re-derived here, never trusted from the caller. */
    @PostMapping("/verdict")
    public Response<Boolean> record(@RequestBody GoldenComparisonInput input) {
        // Non-template axes carry no template rows — absent ids read as 0, the
        // gate validates the shape per axis and never trusts the caller's stats.
        boolean landed = gate.recordComparison(input.templateDomain(), input.templateName(),
                input.comparisonKind(), input.controlRef(), input.candidateRef(),
                input.candidateVersionId() == null ? 0L : input.candidateVersionId(),
                input.controlVersionId() == null ? 0L : input.controlVersionId(),
                input.packName(), input.packVersion(), input.snapshotDigest(), input.pairs(), input.note());
        return Response.builderSuccess(landed);
    }

    /**
     * Pins the project's live in-scope entries as the next golden annotation pack
     * version (append-only rebuild). Building over a project without gold is
     * refused with the entry path, never recorded as an empty pack.
     */
    @PostMapping("/pack/build")
    public Response<GoldenPackSummary> buildPack(@RequestBody GoldenPackBuildInput input) {
        return Response.builderSuccess(packLedger.build(
                input.projectId() == null ? 0L : input.projectId(), input.packName(), input.note()));
    }

    /** Newest version of one named pack (NULL data = never built). */
    @GetMapping("/pack/latest")
    public Response<GoldenPackSummary> latestPack(@RequestParam long projectId, @RequestParam String packName) {
        return Response.builderSuccess(packLedger.latest(projectId, packName));
    }

    /** Bounded pack listing per project, newest-version-first inside each family. */
    @GetMapping("/packs")
    public Response<GoldenPackPageView> packs(
            @RequestParam long projectId,
            @RequestParam(value = "packName", required = false) String packName,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "pageSize", defaultValue = "50") int pageSize) {
        return Response.builderSuccess(packLedger.packsPage(projectId, packName, page, pageSize));
    }

    /**
     * Landing face for one golden pipeline replay verdict (ablation transfer):
     * the three group results measured off-line are re-scored server-side from
     * the annotation titles and produced items and pinned on the shared
     * append-only ledger, so measurement samples stop living only in scratch
     * files. The digest carries the replay-input fingerprint (see
     * /pipeline-watch); recording is data, never a status change.
     */
    @PostMapping("/pipeline-verdict")
    public Response<Boolean> recordPipelineVerdict(@RequestBody GoldenPipelineVerdictInput input) {
        boolean landed = gate.recordPipelineComparison(input.templateDomain(), input.templateName(),
                input.controlRef(), input.candidateRef(), input.packName(), input.packVersion(),
                input.snapshotDigest(), input.expectedTitles(), input.producedItems(),
                input.semanticRates(), input.note());
        return Response.builderSuccess(landed);
    }

    /**
     * Change-watch read : live replay-input fingerprint vs the
     * watermark on the newest pipeline verdict. needsReplay=true means a
     * template release, a route switch or a rebuild happened since the last
     * recorded replay and the auto-replay dispatch owes one more measurement.
     */
    @GetMapping("/pipeline-watch")
    public Response<GoldenPipelineWatchView> pipelineWatch(
            @RequestParam(value = "projectId", defaultValue = "0") long projectId,
            @RequestParam String domain,
            @RequestParam String name) {
        return Response.builderSuccess(pipelineWatch.watch(projectId, domain, name));
    }
}
