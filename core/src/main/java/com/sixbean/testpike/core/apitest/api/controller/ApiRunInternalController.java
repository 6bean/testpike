package com.sixbean.testpike.core.apitest.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunEventsPage;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunExchangeView;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunPreviewView;
import com.sixbean.testpike.core.apitest.api.dto.DraftRunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.RejudgeRunInput;
import com.sixbean.testpike.core.apitest.api.dto.ResponseCompareView;
import com.sixbean.testpike.core.apitest.api.dto.RunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.RunResultInput;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunEventTrail;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunService;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


@RestController
@RequestMapping("/internal/apitest/runs")
public class ApiRunInternalController {

    private final ApiRunService apiRunService;
    /** Shared process-event window door (single source; no run-specific reader). */
    private final TaskEventWindowReader taskEvents;

    public ApiRunInternalController(ApiRunService apiRunService,
                                    TaskEventWindowReader taskEvents) {
        this.apiRunService = apiRunService;
        this.taskEvents = taskEvents;
    }

    
    @PostMapping
    public Response<ApiRunInfo> create(@RequestBody RunCreateInput input) {
        return Response.builderSuccess(
                apiRunService.create(OperatorContext.currentOperatorId(), input));
    }

    /**
     * Draft run: dispatch the editor's current form content without writing the
     * request definition. The frozen payload rides the run row, so history replay
     * and the sent-request snapshot read the same bytes.
     */
    @PostMapping("/draft")
    public Response<ApiRunInfo> createDraft(@RequestBody DraftRunCreateInput input) {
        return Response.builderSuccess(
                apiRunService.createDraft(OperatorContext.currentOperatorId(), input));
    }

    /**
     * "What will be sent" preview: the editor's current form resolved through the
     * dispatch assembly point, nothing persisted and nothing queued.
     */
    @PostMapping("/preview-draft")
    public Response<ApiRunPreviewView> previewDraft(@RequestBody DraftRunCreateInput input) {
        return Response.builderSuccess(apiRunService.previewDraft(input));
    }

    
    @GetMapping("/{id}")
    public Response<ApiRunInfo> get(@PathVariable long id) {
        return Response.builderSuccess(apiRunService.get(id));
    }

    
    @GetMapping
    public Response<List<ApiRunInfo>> listByRequest(@RequestParam long requestId) {
        return Response.builderSuccess(apiRunService.listByRequest(requestId));
    }

    /** Compare two runs' recorded response bodies (404 when either side is gone; 400 when no snapshot). */
    @GetMapping("/compare")
    public Response<ResponseCompareView> compare(@RequestParam long left, @RequestParam long right) {
        return Response.builderSuccess(apiRunService.compare(left, right));
    }

    /** Full request/response/assertion exchange of one run (400 with guidance when unavailable). */
    @GetMapping("/{id}/exchange")
    public Response<ApiRunExchangeView> exchange(@PathVariable long id) {
        return Response.builderSuccess(apiRunService.exchange(id));
    }

    /**
     * Offline re-judge of edited assertion rows against the recorded response of
     * one run: queues a judge-only task, the request is never sent again.
     */
    @PostMapping("/{id}/rejudge")
    public Response<ApiRunInfo> rejudge(@PathVariable long id,
                                        @RequestBody RejudgeRunInput input) {
        return Response.builderSuccess(apiRunService.rejudge(
                OperatorContext.currentOperatorId(), id,
                input == null ? null : input.assertionsJson()));
    }

    /**
     * Run tail read door : replay the apitest-run process stream of one run
     * through the shared window reader (same cursor contract as the
     * extraction / steps / survey tails — no second read chain). The run row
     * is read first, so an unknown id answers the ordinary not-found error
     * instead of a silent empty window; ownership is enforced by the admin
     * bridge from the run's request row.
     */
    @GetMapping("/{id}/process-events")
    public Response<ApiRunEventsPage> processEvents(@PathVariable long id,
                                                    @RequestParam(defaultValue = "0") long cursor,
                                                    @RequestParam(required = false) Integer limit) {
        apiRunService.get(id);
        String anchor = ApiRunEventTrail.anchor(id);
        return Response.builderSuccess(new ApiRunEventsPage(
                taskEvents.since(ApiRunEventTrail.JOB_KIND, anchor, anchor, cursor, limit)));
    }

    
    @PutMapping("/{id}/result")
    public Response<ApiRunInfo> recordResult(@PathVariable long id,
                                             @RequestBody RunResultInput input) {
        return Response.builderSuccess(apiRunService.recordResult(id,
                input.status() == null ? -1 : input.status(), input.durationMs(),
                input.assertDetailJson(), input.artifactRef(), input.errorMsg()));
    }

    
    @DeleteMapping("/{id}")
    public Response<Void> delete(@PathVariable long id) {
        apiRunService.delete(OperatorContext.currentOperatorId(), id);
        return Response.builderSuccess(null);
    }

    
    @DeleteMapping
    public Response<Void> clearUnpromoted(@RequestParam long requestId) {
        apiRunService.clearUnpromoted(requestId);
        return Response.builderSuccess(null);
    }
}
