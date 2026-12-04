package com.sixbean.testpike.admin.quality.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.quality.api.dto.QualityInsightOverview;
import com.sixbean.testpike.admin.quality.api.dto.QualityPipelineOverview;
import com.sixbean.testpike.admin.quality.infrastructure.remote.client.CoreQualityClient;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/v1/quality")
public class QualityPipelineController {

    private final CoreQualityClient coreQualityClient;
    private final ProjectAccessGuard guard;

    public QualityPipelineController(CoreQualityClient coreQualityClient, ProjectAccessGuard guard) {
        this.coreQualityClient = coreQualityClient;
        this.guard = guard;
    }

    
    @GetMapping("/pipeline")
    public Response<QualityPipelineOverview> pipeline(@RequestParam(required = false) Long projectId,
                                                      @RequestParam(required = false) String month) {
        assertProjectViewable(projectId);
        return Response.builderSuccess(coreQualityClient.pipeline(projectId, month));
    }

    @GetMapping("/insight")
    public Response<QualityInsightOverview> insight(@RequestParam(required = false) Long projectId,
                                                    @RequestParam(required = false, defaultValue = "6") int months) {
        assertProjectViewable(projectId);
        return Response.builderSuccess(coreQualityClient.insight(projectId, months));
    }

    /** One door guard for every quality read: platform scope is admin-only, project scope must be viewable. */
    private void assertProjectViewable(Long projectId) {
        CurrentUser user = UserContext.current();
        if (projectId == null) {
            if (!guard.isSystemManager(user)) {
                throw new ServiceException(
                        "Platform-wide quality metrics (empty projectId query parameter) are visible to"
                            + " system administrators only. Pick a project in the header project picker,"
                            + " then reopen the quality dashboard.", 403)
                        .withMessageKey("admin.qualityPlatformAdmin");
            }
        } else {
            guard.assertCanView(user, projectId);
        }
    }
}
