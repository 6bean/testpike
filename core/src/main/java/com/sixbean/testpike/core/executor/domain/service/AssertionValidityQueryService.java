package com.sixbean.testpike.core.executor.domain.service;

import com.sixbean.testpike.core.executor.api.dto.AssertPerturbSummary;

import java.util.List;

/**
 * Read face of the assertion-validity mutation channel: the per-case
 * invalid-assertion account settled by the probe writeback. One single
 * aggregation serves every display face (case detail and coverage), so no
 * consumer re-derives counters from raw ledger rows.
 */
public interface AssertionValidityQueryService {

    /**
     * Aggregated probe rows for the given cases. Cases without any probe
     * row are absent from the result — the caller distinguishes the honest
     * empty state from a measured rate. Null or empty input yields an
     * empty list without touching SQL.
     */
    List<AssertPerturbSummary> summariesByCaseIds(List<Long> caseIds);
}
