package com.sixbean.testpike.admin.apitest.infrastructure.remote.client;

import com.sixbean.testpike.admin.apitest.api.dto.ApiRunEventsPage;
import com.sixbean.testpike.admin.apitest.api.dto.ApiRunExchangeView;
import com.sixbean.testpike.admin.apitest.api.dto.DraftRunCreateRequest;
import com.sixbean.testpike.admin.apitest.api.dto.ResponseCompareView;
import com.sixbean.testpike.admin.apitest.api.dto.RunCreateRequest;
import com.sixbean.testpike.admin.apitest.api.dto.RunPreviewView;
import com.sixbean.testpike.admin.apitest.api.dto.RunView;

import java.util.List;


public interface CoreApiRunClient {

    
    RunView createRun(RunCreateRequest request);

    /** Draft run: same dispatch path, envelope assembled from the frozen payload. */
    RunView createDraftRun(DraftRunCreateRequest request);

    /** "What will be sent" preview of the current form (nothing persisted, nothing queued). */
    RunPreviewView previewDraftRun(DraftRunCreateRequest request);

    
    RunView getRun(long id);

    
    List<RunView> listRunsByRequest(long requestId);

    /** Compare two runs' recorded response snapshots (tri-state decision and
     * diff vocabulary live in core; a 400 for "no snapshot" passes through). */
    ResponseCompareView compareRuns(long leftRunId, long rightRunId);

    /** Recorded request/response/assertion exchange of one run (core answers
     * 400 with guidance when the snapshot is unavailable). */
    ApiRunExchangeView exchangeRun(long id);

    /** Offline re-judge of edited assertion rows against the recorded response
     * of one run; the request itself is never sent again. Null payload defers
     * to core's named refusal (no admin-side validation, single judgment
     * source). */
    RunView rejudgeRun(long id, String assertionsJson);

    /** One cursor window of the run tail (shared process-event ledger; a null
     * limit defers to the core hot key ai.stream.chunk-size). */
    ApiRunEventsPage runProcessEvents(long id, long cursor, Integer limit);

    
    void deleteRun(long id);

    
    void clearRuns(long requestId);
}
