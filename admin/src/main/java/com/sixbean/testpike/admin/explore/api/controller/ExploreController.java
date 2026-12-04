package com.sixbean.testpike.admin.explore.api.controller;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.app.component.LocalRoleMapper;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.explore.api.dto.ExploreCancelView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreCreateInput;
import com.sixbean.testpike.admin.explore.api.dto.ExploreCreateRequest;
import com.sixbean.testpike.admin.explore.api.dto.ExploreCreateResultView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreDetailView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreSessionView;
import com.sixbean.testpike.admin.explore.api.dto.ExploreToCasesRequest;
import com.sixbean.testpike.admin.explore.infrastructure.remote.client.ExploreCoreClient;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.common.exception.BizErrorCode;
import com.sixbean.testpike.common.exception.ServiceException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;



@RestController
@RequestMapping("/api/v1/explore")
public class ExploreController {

    private final ExploreCoreClient exploreClient;
    private final ProjectAccessGuard accessGuard;

    public ExploreController(ExploreCoreClient exploreClient, ProjectAccessGuard accessGuard) {
        this.exploreClient = exploreClient;
        this.accessGuard = accessGuard;
    }

    
    @GetMapping("/sessions")
    public Response<PageView<ExploreSessionView>> list(@RequestParam long projectId,
                                                       @RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "20") int size,
                                                       @RequestParam(required = false) String sortBy,
                                                       @RequestParam(required = false) String sortDir) {
        CurrentUser user = UserContext.current();
        accessGuard.assertCanView(user, projectId);
        return Response.builderSuccess(exploreClient.list(projectId, page, size, sortBy, sortDir));
    }

    
    @RequirePermission("perm:script:explore")
    @PostMapping("/sessions")
    public Response<ExploreCreateResultView> create(@RequestBody ExploreCreateRequest request) {
        CurrentUser user = UserContext.current();
        accessGuard.assertCanView(user, request.projectId());
        assertExploreRole(user, request.projectId());
        ExploreCreateInput input = new ExploreCreateInput(
                request.goalText(), request.startUrl(), request.envId(), request.credRef(),
                request.loginStateName());
        if (!Boolean.TRUE.equals(request.confirm())) {
            return Response.builderSuccess(
                    new ExploreCreateResultView(null, exploreClient.estimate(request.projectId(), input)));
        }
        ExploreSessionView session = exploreClient.create(
                request.projectId(), input, UserContext.currentUserId());
        return Response.builderSuccess(new ExploreCreateResultView(session, null));
    }

    
    @GetMapping("/sessions/{id}")
    public Response<ExploreDetailView> detail(@PathVariable long id) {
        ExploreSessionView session = exploreClient.get(id);
        CurrentUser user = UserContext.current();
        accessGuard.assertCanView(user, session.projectId());
        return Response.builderSuccess(
                new ExploreDetailView(session, exploreClient.steps(id)));
    }

    /**
     * Operator answer door of the exploration detail page: the question card
     * posts the picked option (or free text) here, core resumes the parked run
     * and owns the single dispatch. Membership is checked against the owning
     * project resolved from the session row before anything is forwarded; a
     * replayed press answers {@code dispatched=false} instead of an error so
     * the card can seal on the first press.
     */
    @RequirePermission("perm:script:explore")
    @PostMapping("/sessions/{id}/answers")
    public Response<com.sixbean.testpike.admin.explore.api.dto.ExploreAnswerAckView> submitAnswer(
            @PathVariable long id,
            @RequestBody com.sixbean.testpike.admin.explore.api.dto.ExploreAnswerInput input) {
        ExploreSessionView session = exploreClient.get(id);
        CurrentUser user = UserContext.current();
        accessGuard.assertCanView(user, session.projectId());
        assertExploreRole(user, session.projectId());
        return Response.builderSuccess(exploreClient.submitAnswer(id, input, user.userId()));
    }

    /**
     * Explore session process tail (R62 A-face): the owning project is resolved
     * server-side from the session row and guarded before any ledger row is
     * forwarded, so a non-member never tails another project's exploration run.
     * Paging replays the core cursor window (strictly increasing row id), the
     * same contract as the generation/probe tails — no explore-specific model.
     */
    @GetMapping("/sessions/{id}/process-events")
    public Response<List<com.sixbean.testpike.admin.ai.api.dto.AiTaskEventView>> processEvents(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") long cursor,
            @RequestParam(required = false) Integer limit) {
        ExploreSessionView session = exploreClient.get(id);
        accessGuard.assertCanView(UserContext.current(), session.projectId());
        return Response.builderSuccess(exploreClient.processEvents(id, cursor, limit));
    }

    /**
     * Process-run history revisit door (R67): same membership posture as the
     * cursor window above — the owning project is resolved server-side from
     * the session row and guarded before any ledger aggregate is forwarded.
     * Rows share the AiTaskRunView shape of the probe-runs reference.
     */
    @GetMapping("/sessions/{id}/process-runs")
    public Response<List<com.sixbean.testpike.admin.ai.api.dto.AiTaskRunView>> processRuns(
            @PathVariable long id, @RequestParam(required = false) Integer limit) {
        ExploreSessionView session = exploreClient.get(id);
        accessGuard.assertCanView(UserContext.current(), session.projectId());
        return Response.builderSuccess(exploreClient.processRuns(id, limit));
    }

    
    @GetMapping("/sessions/{id}/steps/{seq}/screenshot")
    public Response<String> screenshot(@PathVariable long id, @PathVariable int seq) {
        ExploreSessionView session = exploreClient.get(id);
        accessGuard.assertCanView(UserContext.current(), session.projectId());
        return Response.builderSuccess(exploreClient.screenshotUrl(id, seq));
    }

    
    @RequirePermission("perm:script:explore")
    @PostMapping("/sessions/{id}/to-cases")
    public Response<List<Long>> toCases(@PathVariable long id,
                                        @RequestBody ExploreToCasesRequest request) {
        ExploreSessionView session = exploreClient.get(id);
        CurrentUser user = UserContext.current();
        accessGuard.assertCanView(user, session.projectId());
        assertExploreRole(user, session.projectId());
        return Response.builderSuccess(
                exploreClient.toCases(id, request, UserContext.currentUserId()));
    }

    
    /**
     * Roam close-list panel: run attribution and the anomaly ledger of
     * one session merged into a single read. The owning project is resolved
     * server-side from the session row and guarded first; a session that
     * never became a roam run answers an empty panel, never an error, so the
     * screen renders "no roam anomalies" without a failure toast.
     */
    @GetMapping("/sessions/{id}/roam")
    public Response<com.sixbean.testpike.admin.explore.api.dto.RoamClosePanelView> roamPanel(
            @PathVariable long id) {
        ExploreSessionView session = exploreClient.get(id);
        accessGuard.assertCanView(UserContext.current(), session.projectId());
        com.sixbean.testpike.admin.explore.api.dto.RoamRunInfoView run =
                exploreClient.roamRunOfSession(id);
        if (run == null) {
            return Response.builderSuccess(
                    com.sixbean.testpike.admin.explore.api.dto.RoamClosePanelView.empty());
        }
        com.sixbean.testpike.admin.explore.api.dto.RoamAnomalyListView window =
                exploreClient.roamAnomalies(run.runId());
        return Response.builderSuccess(
                new com.sixbean.testpike.admin.explore.api.dto.RoamClosePanelView(
                        run, window.rows(), window.total()));
    }

    /**
     * Raise one defect draft per still-open anomaly of this session's roam
     * run. The run id is resolved from the ledger row (never from the
     * caller), the same door posture as toCases: membership + project lead
     * or tester + permission key, drafts then wait on the human confirmation
     * gate downstream.
     */
    @RequirePermission("perm:script:explore")
    @PostMapping("/sessions/{id}/roam/defect-drafts")
    public Response<Integer> roamDefectDrafts(@PathVariable long id) {
        long runId = resolveRoamRunForWrite(id);
        return Response.builderSuccess(
                exploreClient.raiseRoamDefectDrafts(runId, UserContext.currentUserId()));
    }

    /** Convert one anomaly of this session's roam run into a regression case. */
    @RequirePermission("perm:script:explore")
    @PostMapping("/sessions/{id}/roam/anomalies/{anomalyId}/to-case")
    public Response<Long> roamAnomalyToCase(@PathVariable long id, @PathVariable long anomalyId) {
        long runId = resolveRoamRunForWrite(id);
        return Response.builderSuccess(exploreClient.roamAnomalyToCase(
                runId, anomalyId, UserContext.currentUserId()));
    }

    /**
     * Shared write-door posture for the two roam close actions: read the
     * session row, guard membership, require the project lead / tester role,
     * then resolve the run id from the roam ledger. A session without a roam
     * run is refused with the entry path spelled out (cause names the
     * session id, fix points at the explore screen).
     */
    private long resolveRoamRunForWrite(long sessionId) {
        ExploreSessionView session = exploreClient.get(sessionId);
        CurrentUser user = UserContext.current();
        accessGuard.assertCanView(user, session.projectId());
        assertExploreRole(user, session.projectId());
        com.sixbean.testpike.admin.explore.api.dto.RoamRunInfoView run =
                exploreClient.roamRunOfSession(sessionId);
        if (run == null) {
            throw new ServiceException(
                    "Exploration session #" + sessionId + " has no roaming run records, so this action was not executed. "
                            + "Closure actions require a target-driven roaming visit: create a session with a roaming "
                            + "goal on the Autonomous Exploration page, finish the visit, then start this action from the closure panel.",
                    BizErrorCode.NOT_FOUND).withMessageKey("admin.exploreNoRogueRun", sessionId);
        }
        return run.runId();
    }

    @DeleteMapping("/sessions/{id}")
    public Response<ExploreCancelView> delete(@PathVariable long id) {
        ExploreSessionView session = exploreClient.get(id);
        CurrentUser user = UserContext.current();
        if (!accessGuard.isAdmin(user)
                && (session.createdBy() == null || session.createdBy() != user.userId())) {
            throw new ServiceException(
                    "Only the creator of an exploration session, or a system administrator, may cancel or clean it up: "
                    + "check your own sessions on the Autonomous Exploration list; to manage another creator's session, "
                    + "ask an administrator to grant the system administrator role in System Management - Role Management (Role Management page).",
                    BizErrorCode.FORBIDDEN).withMessageKey("admin.exploreCancelNeedsOwner");
        }
        return Response.builderSuccess(exploreClient.cancelSession(id));
    }


    
    private void assertExploreRole(CurrentUser user, long projectId) {
        if (accessGuard.memberRole(user, projectId) >= 2) {
            return;
        }
        if (user.roles() != null && user.roles().contains(LocalRoleMapper.ROLE_TESTER)) {
            return;
        }
        throw new ServiceException(
                "This action is limited to the project owner or testers: ask the project owner to grant your "
                + "member access to this project (Project Management page), or retry with an account that already has it.",
                BizErrorCode.FORBIDDEN).withMessageKey("admin.exploreNeedsMemberRole");
    }
}
