package com.sixbean.testpike.core.judge.domain.service;

import com.sixbean.testpike.core.judge.api.dto.JudgeRunPageView;
import com.sixbean.testpike.core.judge.api.dto.RunCreateInput;
import com.sixbean.testpike.core.judge.api.dto.RunView;

import java.util.List;


public interface JudgeRunService {

    
    RunView createRun(RunCreateInput input);

    
    RunView detail(Long id);

    /**
     * Evaluation-run history page (AW4 facade; direct read, newest first).
     * Filters optional: blank evalsetName = no filter, null status = all
     * states. Size bound 1..200 follows the TREND_LIMIT_MAX precedent —
     * an unbounded scan is rejected fail-closed, never silently clamped.
     */
    JudgeRunPageView listRuns(String evalsetName, Integer status, int page, int size);

    /**
     * Every run bound to one eval-set version, newest first, bounded by
     * {@code limit}. Feeds read faces that need the whole version segment rather
     * than one paginated screen (the target comparison picks one run per target
     * out of this segment). A blank name, a missing version or an out-of-range
     * limit is rejected fail-closed — never silently clamped.
     */
    List<RunView> listVersionRuns(String evalsetName, Integer evalsetVersion, int limit);

    
    void start(Long id);

    
    void finish(Long id, boolean success);

    /**
     * Closes the run once every sample of its bound eval-set version carries a
     * score. Idempotent: calling it again after closure is a no-op returning
     * false, so concurrent score intake never raises a state error.
     *
     * @return true when this call moved the run from running to done
     */
    boolean convergeIfAllScored(Long runId);
}
