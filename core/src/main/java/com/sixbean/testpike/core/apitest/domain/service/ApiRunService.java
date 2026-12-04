package com.sixbean.testpike.core.apitest.domain.service;

import com.sixbean.testpike.core.apitest.api.dto.ApiRunExchangeView;
import com.sixbean.testpike.core.apitest.api.dto.ApiRunInfo;
import com.sixbean.testpike.core.apitest.api.dto.ResponseCompareView;
import com.sixbean.testpike.core.apitest.api.dto.DraftRunCreateInput;
import com.sixbean.testpike.core.apitest.api.dto.RunCreateInput;

import java.util.List;

/**
 * <p>Status 4 = honest skip : an unsatisfied request
 * precondition, or a hop suppressed by the collection interruption mode.
 */
public interface ApiRunService {

    
    ApiRunInfo create(Long operatorId, RunCreateInput input);

    /**
     * Dispatch the editor's current (unsaved) form content without writing the
     * request definition: the frozen draft payload rides the run row
     * ({@code source='draft'}) and the envelope is assembled from it through the
     * same single build path as a saved run.
     */
    ApiRunInfo createDraft(Long operatorId, DraftRunCreateInput input);

    /**
     * "What will be sent" preview of the editor's current form: the request the
     * run would dispatch (method, final URL, headers, body) plus its assertion
     * rows, resolved at the same assembly point as dispatch and masked where a
     * value carries a credential. Nothing is persisted and no executor task is
     * queued.
     */
    com.sixbean.testpike.core.apitest.api.dto.ApiRunPreviewView previewDraft(DraftRunCreateInput input);

    
    ApiRunInfo get(long runId);

    
    List<ApiRunInfo> listByRequest(long requestId);

    
    ApiRunInfo recordResult(long runId, int status, Long durationMs, String assertDetailJson,
                            String artifactRef, String errorMsg);

    
    ApiRunInfo recordResult(long runId, int status, Long durationMs, String assertDetailJson,
                            String artifactRef, String errorMsg, String storedVarsJson);

    
    void delete(Long operatorId, long runId);

    
    void clearUnpromoted(long requestId);

    /**
     * Compare the recorded response bodies of two runs (W-c5 run-history diff).
     * <p>Either side missing → 404; a run without a dispatched exec task or
     * without a step-1 response snapshot → 400 (honest "nothing to compare",
     * never a fabricated empty diff). The read path decides the format
     * tri-state: JSON four-color leaf diff / line-level text diff / binary
     * SHA-256 digest only.
     */
    ResponseCompareView compare(long leftRunId, long rightRunId);

    /**
     * Exchange detail of one run: the request / response / assertion triple the
     * console renders. Unknown run → 404; no dispatch row or no step-1 snapshot
     * yet → 400 with an actionable sentence (never an empty shell).
     */
    ApiRunExchangeView exchange(long runId);

    /**
     * Offline re-judge: judge the submitted assertion rows against the recorded
     * response snapshot of {@code sourceRunId} without sending the request
     * again. The verdict is produced by the executor judge-only entry (the same
     * row rules as an online run — no second implementation in this service),
     * dispatched as an ordinary API run task whose envelope carries the rebuilt
     * snapshot; the outcome rides the shared result finalizer. Unknown source
     * run → 404; no step-1 snapshot → 400 with guidance; a payload that is not
     * an assertion array → 400 echoing the submitted value.
     */
    ApiRunInfo rejudge(Long operatorId, long sourceRunId, String assertionsJson);
}
