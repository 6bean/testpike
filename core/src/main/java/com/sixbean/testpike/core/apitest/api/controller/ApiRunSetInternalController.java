package com.sixbean.testpike.core.apitest.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunEventsPage;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetClosure;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetDetail;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetInfo;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetPageView;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunSetPreviewStep;
import com.sixbean.testpike.core.apitest.api.dto.ClosureRunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.RunSetCreateInput;
import com.sixbean.testpike.core.apitest.domain.component.ApiRunEventTrail;
import com.sixbean.testpike.core.apitest.domain.service.ApiRunSetService;
import com.sixbean.testpike.core.events.domain.component.TaskEventWindowReader;
import com.sixbean.testpike.core.audit.domain.component.OperatorContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Internal endpoints for whole-collection runs ; core service layer,
 * consumed only by the admin bridge — executor traffic never reaches this port).
 * <p>Operator id arrives via X-Operator-Id (audit closure, same posture as
 * ApiRunInternalController). Validation/ownership guards stay inside the service
 * (single source); this controller only receives, delegates, wraps.
 */
@RestController
@RequestMapping("/internal/apitest/run-sets")
public class ApiRunSetInternalController {

    private final ApiRunSetService apiRunSetService;
    /** Shared process-event window door (single source; no run-set-specific reader). */
    private final TaskEventWindowReader taskEvents;

    public ApiRunSetInternalController(ApiRunSetService apiRunSetService,
                                       TaskEventWindowReader taskEvents) {
        this.apiRunSetService = apiRunSetService;
        this.taskEvents = taskEvents;
    }

    /** Open a collection run (missing collection 404; foreign env 400; bad mode 400). */
    @PostMapping
    public Response<ApiRunSetInfo> create(@RequestBody RunSetCreateInput input) {
        return Response.builderSuccess(
                apiRunSetService.create(OperatorContext.currentOperatorId(), input));
    }

    /** Detail read-model: ledger plus every child step in seq_no order (404 when missing). */
    @GetMapping("/{id}")
    public Response<ApiRunSetDetail> detail(@PathVariable long id) {
        return Response.builderSuccess(apiRunSetService.detail(id));
    }

    /**
     * Whole-collection run tail read door : one run set anchors the same
     * process stream its hops write (kind + three-key anchor single source on
     * {@link ApiRunEventTrail}). The ledger row is read first, so an unknown
     * set answers the ordinary not-found error instead of a silent empty
     * window; ownership is enforced by the admin bridge from the ledger
     * project. A separate door from the per-run one on purpose: the per-run
     * door refuses a run-set id by design.
     */
    @GetMapping("/{id}/process-events")
    public Response<ApiRunEventsPage> processEvents(@PathVariable long id,
                                                    @RequestParam(defaultValue = "0") long cursor,
                                                    @RequestParam(required = false) Integer limit) {
        apiRunSetService.detail(id);
        String anchor = ApiRunEventTrail.anchor(id);
        return Response.builderSuccess(new ApiRunEventsPage(
                taskEvents.since(ApiRunEventTrail.JOB_KIND, anchor, anchor, cursor, limit)));
    }

    /** Launch-preview: tree order + dependency arrows for one collection (404 when missing). */
    @GetMapping("/previews")
    public Response<List<ApiRunSetPreviewStep>> preview(@RequestParam long collectionId) {
        return Response.builderSuccess(apiRunSetService.preview(collectionId));
    }

    /** Dependency closure of one request: earlier producers plus uncloseable keys. */
    @GetMapping("/closures")
    public Response<ApiRunSetClosure> closure(@RequestParam long collectionId,
                                              @RequestParam long requestId) {
        return Response.builderSuccess(apiRunSetService.closure(collectionId, requestId));
    }

    /** Launch a dependency-closure run (predecessors + target pinned in tree order). */
    @PostMapping("/closure-runs")
    public Response<ApiRunSetInfo> createClosureRun(@RequestBody ClosureRunCreateInput input) {
        return Response.builderSuccess(
                apiRunSetService.createClosureRun(OperatorContext.currentOperatorId(), input));
    }

    /** One paged window of the collection's run-set history, newest first. */
    @GetMapping
    public Response<ApiRunSetPageView> listByCollection(@RequestParam long collectionId,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "20") int pageSize) {
        return Response.builderSuccess(apiRunSetService.listByCollection(collectionId, page, pageSize));
    }
}
