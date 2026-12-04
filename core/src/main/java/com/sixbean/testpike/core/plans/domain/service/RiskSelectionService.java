package com.sixbean.testpike.core.plans.domain.service;

import com.sixbean.testpike.core.plans.domain.component.RiskSelectionCandidate;
import com.sixbean.testpike.core.plans.domain.component.RiskSelectionDecision;
import com.sixbean.testpike.core.plans.domain.component.TraceObjectRef;
import java.time.LocalTime;
import java.util.List;

/**
 * Change-driven execution selector (risk-subset vs full sweep).
 *
 * The trigger surface of the CI/API run intake asks this service which cases
 * of a change set actually execute; the answer always carries the disclosed
 * skip tail so the report can name every skipped case's basis. Modes come
 * from hot-updatable configuration only — nothing about the budget is baked
 * into code paths.
 */
public interface RiskSelectionService {

    /**
     * Apply the configured selection mode to an already-resolved candidate list.
     *
     * @param candidates closure-resolved cases; empty input decides an empty outcome
     * @param now        trigger time-of-day, used only by night-full mode
     * @return decision with subset, skip tail and cutline disclosure
     */
    RiskSelectionDecision decide(List<RiskSelectionCandidate> candidates, LocalTime now);

    /**
     * Resolve the traceability closure of a change diff, then decide on it.
     *
     * @param changedObjects objects named by the change; empty means empty closure
     * @param now            trigger time-of-day for night-full mode
     * @return decision; hop budget and statistics window are read from the
     *         hot-updatable closure keys
     */
    RiskSelectionDecision decideForChange(List<TraceObjectRef> changedObjects, LocalTime now);
}
