package com.sixbean.testpike.admin.mock.api.controller;

import com.sixbean.testpike.admin.mock.api.dto.MockSpaceCreateRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpacePolicyRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpaceTransitionRequest;
import com.sixbean.testpike.admin.mock.api.dto.MockSpaceView;
import com.sixbean.testpike.admin.mock.infrastructure.remote.client.CoreMockRuleClient;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Mock space admin bridge ( pack C — interface-simulation management
 * surface, first API face of the mock domain).
 * <p>Permission keys from the catalog: list=read (perm:mock:read), create=write
 * (perm:mock:write), transition=publish (perm:mock:publish, ). The
 * traffic-quota key is registered for the later AG pack that opens its face.
 * <p>Thin bridge: every gate (space-key shape, production-env ban, H1 project
 * isolation) is the core save-chain single point — no second check here
 * (red line 6), human-worded errors propagate untouched.
 */
@RestController
@RequestMapping("/api/v1/mock/spaces")
public class MockSpaceController {

    private final CoreMockRuleClient coreMockRuleClient;

    public MockSpaceController(CoreMockRuleClient coreMockRuleClient) {
        this.coreMockRuleClient = coreMockRuleClient;
    }

    /** Spaces of one project in routing order (empty list = honest empty state). */
    @GetMapping
    @RequirePermission("perm:mock:read")
    public Response<List<MockSpaceView>> list(@RequestParam long projectId) {
        return Response.builderSuccess(coreMockRuleClient.listSpaces(projectId));
    }

    /** Create a space (owner travels in the body; core splits validation and persistence). */
    @PostMapping
    @RequirePermission("perm:mock:write")
    public Response<Long> create(@RequestBody MockSpaceCreateRequest request) {
        if (request.projectId() == null) {
            throw new ServiceException(
                    "Creating a Mock space needs the owning project (projectId) - pick the project in the "
                    + "top bar first, then submit via the \"New Mock Space\" button on the Mock Spaces page", 400);
        }
        return Response.builderSuccess(
                coreMockRuleClient.createSpace(request.projectId(), request.toInput()));
    }

    /**
     * Publish (targetStatus=1) or retire (targetStatus=2) a space. Consumes the
     * APPROVE-family key perm:mock:publish — publishing is a management act, so
     * developers/testers get the human-worded 403 from the permission door, not
     * a silent button. The bridge only guards missing numbers; edge legality,
     * the publish-time production-env re-check and the 40901 optimistic-lock
     * conflict are core's single point (red line 6) and propagate verbatim.
     */
    @PostMapping("/{spaceId}/transition")
    @RequirePermission("perm:mock:publish")
    public Response<MockSpaceView> transition(@PathVariable long spaceId,
                                              @RequestBody MockSpaceTransitionRequest request) {
        if (request.targetStatus() == null) {
            throw new ServiceException("A space status transition needs a target status (targetStatus: 1=publish, 2=retire) - "
                    + "use the \"Publish\" or \"Retire\" action on the space row of the Mock Spaces page, then retry", 400);
        }
        if (request.expectedVersion() == null) {
            throw new ServiceException("A space status transition must carry the current version (expectedVersion, "
                    + "taken from the space row) - refresh the Mock Spaces list to load the latest value, then retry", 400);
        }
        return Response.builderSuccess(coreMockRuleClient.transitionSpace(
                spaceId, request.targetStatus(), request.expectedVersion()));
    }

    /**
 * Save the space's miss ladder : what an unmatched request
 * does — passthrough forwards to the bound target, reject answers the plain
 * 404, llm-fallback runs the derived ladder with the gated AI rung.
 * Consumes the EDIT key perm:mock:write (configuration act, same family as
 * space create). The bridge only guards missing numbers; rung-name legality
 * lives in the shared MockMissPolicies spectrum inside core's policy door
 * and the 40901 optimistic-lock conflict propagates verbatim (red line 6).
 */
    @PutMapping("/{spaceId}/policy")
    @RequirePermission("perm:mock:write")
    public Response<MockSpaceView> updatePolicy(@PathVariable long spaceId,
                                                @RequestBody MockSpacePolicyRequest request) {
        if (request.missPolicy() == null || request.missPolicy().isBlank()) {
            throw new ServiceException("Saving the miss policy needs a tier (missPolicy: passthrough / reject / "
                    + "llm-fallback) - open the \"Miss Policy\" section of the space on the Mock Spaces page, "
                    + "pick a tier and save", 400);
        }
        if (request.expectedVersion() == null) {
            throw new ServiceException("Saving the miss policy must carry the current version (expectedVersion, "
                    + "taken from the space row) - refresh the Mock Spaces list to load the latest value, then retry", 400);
        }
        return Response.builderSuccess(coreMockRuleClient.updateMissPolicy(
                spaceId, request.missPolicy(), request.expectedVersion()));
    }
}
