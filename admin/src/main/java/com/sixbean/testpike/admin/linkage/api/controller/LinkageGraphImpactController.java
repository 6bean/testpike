package com.sixbean.testpike.admin.linkage.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.linkage.infrastructure.remote.client.CoreLinkageImpactClient;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.common.linkage.LinkageGraphImpact;
import com.sixbean.testpike.common.linkage.LinkageGraphPageView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Unified test knowledge-graph read door: one call answers everything a
 * saved object touches downstream — affected requirements, cases, page
 * elements and historical defects — over the existing edge tables, walked
 * in one read (no new table, this door never writes). Permission posture
 * follows the pending-impact bridge precedent: the owning project is
 * whatever core resolves from the origin object itself; a caller-supplied
 * projectId only names the viewer's segment and can never widen it. An
 * object that reaches nothing has no ledger to disclose and answers empty
 * without a segment (zero-reach stays zero-disturbance by construction);
 * a non-empty answer must be read from inside its owning project's page.
 * Facet groups page per group (S-group contract) with honest full totals
 * travelling alongside the segment.
 */
@RestController
@RequestMapping("/api/v1/linkage-graph")
public class LinkageGraphImpactController {

    private final CoreLinkageImpactClient client;
    private final ProjectAccessGuard guard;

    public LinkageGraphImpactController(CoreLinkageImpactClient client,
                                        ProjectAccessGuard guard) {
        this.client = client;
        this.guard = guard;
    }

    /**
     * Reach set of one saved object, faceted and paged.
     *
     * @param upstreamType origin kind: case / requirement / api_spec /
     *                     web_element / defect; any other value is refused
     *                     by the core kernel naming the offending value
     * @param upstreamId origin row id; a deleted origin is refused the same way
     * @param projectId  viewer's project segment (top-bar selection)
     * @param page       1-based facet page, clamped below
     * @param pageSize   rows per facet group, clamped to the shipped bound
     */
    @GetMapping("/impact")
    @RequirePermission("perm:project:project-view")
    public Response<LinkageGraphPageView> graph(@RequestParam String upstreamType,
                                                 @RequestParam long upstreamId,
                                                 @RequestParam(required = false) Long projectId,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "50") int pageSize) {
        LinkageGraphImpact reach = client.graph(upstreamType, upstreamId);
        if (projectId != null && !projectId.equals(reach.projectId())) {
            throw new ServiceException("This object belongs to project " + reach.projectId()
                    + "; switch the header project picker to that project, then open its"
                    + " upstream/downstream impact graph there.",
                    BizErrorCode.FORBIDDEN).withMessageKey("linkage.graphForeignProject", reach.projectId());
        }
        if (projectId == null && reach.reachedTotal() > 0) {
            throw new ServiceException("Select the owning project in the header project picker"
                    + " (parameter projectId), then open the impact graph to see the requirements,"
                    + " cases, page elements and historical defects this object reaches.",
                    BizErrorCode.VALIDATION_ERROR).withMessageKey("linkage.graphNeedsProject");
        }
        if (projectId != null) {
            CurrentUser user = UserContext.current();
            guard.assertCanView(user, projectId);
        }
        return Response.builderSuccess(LinkageGraphPageView.of(reach, page, pageSize));
    }
}
