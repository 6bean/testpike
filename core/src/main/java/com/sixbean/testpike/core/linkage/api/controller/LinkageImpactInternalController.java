package com.sixbean.testpike.core.linkage.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.linkage.LinkageDraftImpact;
import com.sixbean.testpike.common.linkage.LinkageGraphGroundingRow;
import com.sixbean.testpike.common.linkage.LinkageGraphImpact;
import com.sixbean.testpike.common.linkage.LinkageGraphPageView;
import com.sixbean.testpike.common.linkage.LinkagePendingImpacts;
import com.sixbean.testpike.core.linkage.domain.service.LinkageGraphQueryService;
import com.sixbean.testpike.core.linkage.domain.service.LinkageImpactQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


/**
 * Pending downstream-impact query, internal seam ( user-facing card
 * panel; admin bridges it after its own project-view permission guard, so the
 * ledger never trusts a client-supplied projectId — the upstream coordinates
 * are the anchor, same posture as the proposal store's internal interface).
 */
@RestController
@RequestMapping("/internal/linkage-impacts")
public class LinkageImpactInternalController {

    private final LinkageImpactQueryService queryService;
    private final LinkageGraphQueryService graphQueryService;

    public LinkageImpactInternalController(LinkageImpactQueryService queryService,
                                           LinkageGraphQueryService graphQueryService) {
        this.queryService = queryService;
        this.graphQueryService = graphQueryService;
    }

    /**
     * Pending impacts of one upstream object, oldest first; empty = zero
     * impact. The answer carries the owning project resolved from the
     * upstream object itself so the admin bridge can gate on it without
     * ever trusting a caller-supplied projectId.
     */
    @GetMapping("/pending")
    public Response<LinkagePendingImpacts> pending(@RequestParam String upstreamType,
                                                   @RequestParam long upstreamId) {
        return Response.builderSuccess(queryService.findPendingViewByUpstream(upstreamType, upstreamId));
    }

    /**
 * Live ledger anchors for the draft cards of one grouped card (
 * segment D③); the admin bridge adds its project-view gate on the draft
 * rows' own project ids.
 */
    @GetMapping("/by-drafts")
    public Response<List<LinkageDraftImpact>> byDrafts(@RequestParam List<Long> ids) {
        return Response.builderSuccess(queryService.findImpactsByDrafts(ids));
    }

    /**
     * Unified knowledge-graph reach set of one saved object (multi-hop,
     * read-only, no edge copy). The owning project rides the answer,
     * resolved from the origin row itself, so the admin bridge can gate
     * without ever trusting a client-supplied projectId — same posture as
     * /pending. An unknown kind or a deleted origin is refused by the
     * kernel naming the offending value, never answered as an empty graph.
     */
    @GetMapping("/graph")
    public Response<LinkageGraphImpact> graph(@RequestParam String upstreamType,
                                              @RequestParam long upstreamId) {
        return Response.builderSuccess(graphQueryService.queryGraph(upstreamType, upstreamId));
    }

    /**
     * Paged knowledge-graph read for the dialogue pass-through door. The full
     * reach set above would flood a conversation answer, so this door windows
     * every facet group through the shared page view (same S-group contract as
     * the admin bridge, no second windowing rule). Because the dialogue
     * channel has no page context to switch, the project anchor is mandatory
     * and adjudicated here: the owning project the kernel resolved from the
     * origin row must equal the claimed projectId, otherwise the call is
     * refused naming both projects and how to redo it — the reach set of a
     * foreign project is never served, not even page one.
     */
    @GetMapping("/graph/page")
    public Response<LinkageGraphPageView> graphPage(@RequestParam String upstreamType,
                                                    @RequestParam long upstreamId,
                                                    @RequestParam long projectId,
                                                    @RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "50") int pageSize) {
        LinkageGraphImpact reach = graphQueryService.queryGraph(upstreamType, upstreamId);
        if (reach.projectId() != projectId) {
            throw new ServiceException("该对象属于项目 " + reach.projectId()
                    + "，与查询声明的项目 " + projectId
                    + " 不一致；请改用其所属项目 " + reach.projectId()
                    + " 作为 projectId 重新查询，或先切换到该项目再问「这个对象会影响哪些用例/需求」",
                    BizErrorCode.FORBIDDEN)  // no-cjk-keep: the fallback sentence keeps its reader wording
                    .withMessageKey("linkage.impact.page_project_mismatch", reach.projectId(), projectId);
        }
        return Response.builderSuccess(LinkageGraphPageView.of(reach, page, pageSize));
    }

    /**
     * Dialog grounding material: the saved objects one question names by
     * title, each with a compact fact line of what it touches (read-only,
     * same kernel as the graph door above). The ai-service grounding pool is
     * the only consumer; an unreachable kernel costs that source, never the
     * dialog turn (fail-soft lives caller-side, matching the defect corpus).
     */
    @GetMapping("/graph/grounding")
    public Response<List<LinkageGraphGroundingRow>> graphGrounding(@RequestParam long projectId,
                                                                   @RequestParam String question,
                                                                   @RequestParam(defaultValue = "4") int budget) {
        return Response.builderSuccess(graphQueryService.groundingRows(projectId, question, budget));
    }
}
