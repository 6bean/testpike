package com.sixbean.testpike.core.trace.api.controller;

import com.sixbean.testpike.common.clientobject.Response;
import com.sixbean.testpike.core.trace.api.dto.TraceSearchInput;
import com.sixbean.testpike.core.trace.api.dto.TraceSearchResult;
import com.sixbean.testpike.core.trace.domain.component.TraceSearchSupport;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal door for the dialog read-only trace tool. Only ai-service reaches
 * it; the project and account segments ride the request body from the run
 * context, never from the model arguments.
 */
@RestController
@RequestMapping("/internal/trace-search")
public class TraceSearchInternalController {

    private final TraceSearchSupport traceSearchSupport;

    public TraceSearchInternalController(TraceSearchSupport traceSearchSupport) {
        this.traceSearchSupport = traceSearchSupport;
    }

    @PostMapping
    public Response<TraceSearchResult> search(
            @RequestBody TraceSearchInput input,
            @RequestHeader(value = "X-Operator-Id", required = false) Long operatorId) {
        TraceSearchInput scoped = new TraceSearchInput(input.projectId(),
                operatorId != null ? operatorId : input.operatorId(),
                input.source(), input.keyword(), input.caseId(), input.days(), input.limit());
        return Response.builderSuccess(traceSearchSupport.search(scoped));
    }
}
