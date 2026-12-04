package com.sixbean.testpike.admin.apitest.api.controller;

import com.sixbean.testpike.admin.apitest.api.dto.ApiRunEventsPage;
import com.sixbean.testpike.admin.apitest.api.dto.ApiRunExchangeView;
import com.sixbean.testpike.admin.apitest.api.dto.DraftRunCreateRequest;
import com.sixbean.testpike.admin.apitest.api.dto.RejudgeRunRequest;
import com.sixbean.testpike.admin.apitest.api.dto.ResponseCompareView;
import com.sixbean.testpike.admin.apitest.api.dto.RunCreateRequest;
import com.sixbean.testpike.admin.apitest.api.dto.RunPreviewView;
import com.sixbean.testpike.admin.apitest.api.dto.RunView;
import com.sixbean.testpike.admin.apitest.app.component.ApiTestAccessResolver;
import com.sixbean.testpike.admin.apitest.infrastructure.remote.client.CoreApiRunClient;
import com.sixbean.testpike.admin.auth.app.component.UserContext;
import com.sixbean.testpike.admin.project.app.component.ProjectAccessGuard;
import com.sixbean.testpike.admin.rbac.app.component.RequirePermission;
import com.sixbean.testpike.common.clientobject.Response;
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
@RequestMapping("/api/v1/apitest/runs")
public class ApiRunController {

    private final CoreApiRunClient coreApiRunClient;
    private final ApiTestAccessResolver accessResolver;
    private final ProjectAccessGuard guard;

    public ApiRunController(CoreApiRunClient coreApiRunClient,
                            ApiTestAccessResolver accessResolver,
                            ProjectAccessGuard guard) {
        this.coreApiRunClient = coreApiRunClient;
        this.accessResolver = accessResolver;
        this.guard = guard;
    }

    
    @PostMapping
    @RequirePermission("perm:detail:case-tag")
    public Response<RunView> create(@RequestBody RunCreateRequest request) {
        guard.assertCanWriteCase(UserContext.current(),
                accessResolver.projectIdOfRequest(request.requestId()));
        return Response.builderSuccess(coreApiRunClient.createRun(request));
    }

    /**
     * Draft run: dispatch the editor's current form content without writing the
     * request definition. Same write guard as a saved run — a draft is still a
     * real outbound request against the chosen environment.
     */
    @PostMapping("/draft")
    @RequirePermission("perm:detail:case-tag")
    public Response<RunView> createDraft(@RequestBody DraftRunCreateRequest request) {
        guard.assertCanWriteCase(UserContext.current(),
                accessResolver.projectIdOfRequest(request.requestId()));
        return Response.builderSuccess(coreApiRunClient.createDraftRun(request));
    }

    /**
     * "What will be sent" preview of the editor's current form. Read-only: no run
     * row, no executor task — only the resolved request trio with masked values.
     */
    @PostMapping("/preview-draft")
    @RequirePermission("perm:detail:case-tag")
    public Response<RunPreviewView> previewDraft(@RequestBody DraftRunCreateRequest request) {
        guard.assertCanView(UserContext.current(),
                accessResolver.projectIdOfRequest(request.requestId()));
        return Response.builderSuccess(coreApiRunClient.previewDraftRun(request));
    }

    
    @GetMapping("/{id}")
    @RequirePermission("perm:detail:case-tag")
    public Response<RunView> get(@PathVariable long id) {
        RunView run = coreApiRunClient.getRun(id);
        guard.assertCanView(UserContext.current(), accessResolver.projectIdOfRequest(run.requestId()));
        return Response.builderSuccess(run);
    }

    
    @GetMapping
    @RequirePermission("perm:detail:case-tag")
    public Response<List<RunView>> listByRequest(@RequestParam long requestId) {
        guard.assertCanView(UserContext.current(), accessResolver.projectIdOfRequest(requestId));
        return Response.builderSuccess(coreApiRunClient.listRunsByRequest(requestId));
    }

    /**
     * Recorded request/response/assertion exchange of one run — what the
     * console's detail drawer shows and what the "what will be sent" preview
     * shares. The view-guard runs before the hop (a non-member never reaches
     * core); payload text is the stored, already-sanitized snapshot.
     */
    @GetMapping("/{id}/exchange")
    @RequirePermission("perm:detail:case-tag")
    public Response<ApiRunExchangeView> exchange(@PathVariable long id) {
        RunView run = coreApiRunClient.getRun(id);
        guard.assertCanView(UserContext.current(), accessResolver.projectIdOfRequest(run.requestId()));
        return Response.builderSuccess(coreApiRunClient.exchangeRun(id));
    }

    /**
     * Offline re-judge of edited assertion rows against the recorded response of
     * one run: the request is never sent again, only the verdict is recomputed
     * by the executor's judgment source. Write guard on the source run's project
     * runs before the hop (a re-judge still queues executor work); a missing or
     * malformed payload passes through to core's named refusal (no second
     * validation here).
     */
    @PostMapping("/{id}/rejudge")
    @RequirePermission("perm:detail:case-tag")
    public Response<RunView> rejudge(@PathVariable long id,
                                     @RequestBody(required = false) RejudgeRunRequest request) {
        RunView run = coreApiRunClient.getRun(id);
        guard.assertCanWriteCase(UserContext.current(), accessResolver.projectIdOfRequest(run.requestId()));
        return Response.builderSuccess(coreApiRunClient.rejudgeRun(id,
                request == null ? null : request.assertionsJson()));
    }

    /**
     * Run tail window of one run — the workspace tail and the run-history
     * replay both read this door. Ownership gate = the project of the run's
     * request, resolved here from the run row before the hop (a non-member
     * never reaches core). An absent limit defers to the core hot key
     * ai.stream.chunk-size.
     */
    @GetMapping("/{id}/process-events")
    @RequirePermission("perm:detail:case-tag")
    public Response<ApiRunEventsPage> processEvents(@PathVariable long id,
                                                    @RequestParam(defaultValue = "0") long cursor,
                                                    @RequestParam(required = false) Integer limit) {
        RunView run = coreApiRunClient.getRun(id);
        guard.assertCanView(UserContext.current(), accessResolver.projectIdOfRequest(run.requestId()));
        return Response.builderSuccess(coreApiRunClient.runProcessEvents(id, cursor, limit));
    }

    /**
     * Compare two runs' recorded response bodies (W-c5 run history).
     * Both sides must belong to projects the caller can view — a non-member
     * never reaches core's compare (H1 isolation, guard runs before the hop);
     * the tri-state decision and diff vocabulary stay in core (single source).
     */
    @GetMapping("/compare")
    @RequirePermission("perm:detail:case-tag")
    public Response<ResponseCompareView> compare(@RequestParam long left, @RequestParam long right) {
        RunView leftRun = coreApiRunClient.getRun(left);
        guard.assertCanView(UserContext.current(), accessResolver.projectIdOfRequest(leftRun.requestId()));
        RunView rightRun = coreApiRunClient.getRun(right);
        guard.assertCanView(UserContext.current(), accessResolver.projectIdOfRequest(rightRun.requestId()));
        return Response.builderSuccess(coreApiRunClient.compareRuns(left, right));
    }

    
    @DeleteMapping("/{id}")
    @RequirePermission("perm:detail:case-tag")
    public Response<Void> delete(@PathVariable long id) {
        RunView run = coreApiRunClient.getRun(id);
        guard.assertCanWriteCase(UserContext.current(), accessResolver.projectIdOfRequest(run.requestId()));
        coreApiRunClient.deleteRun(id);
        return Response.builderSuccess(null);
    }

    
    @DeleteMapping
    @RequirePermission("perm:detail:case-tag")
    public Response<Void> clear(@RequestParam long requestId) {
        guard.assertCanWriteCase(UserContext.current(), accessResolver.projectIdOfRequest(requestId));
        coreApiRunClient.clearRuns(requestId);
        return Response.builderSuccess(null);
    }
}
