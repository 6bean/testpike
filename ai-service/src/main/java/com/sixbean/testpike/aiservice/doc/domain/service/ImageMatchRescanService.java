package com.sixbean.testpike.aiservice.doc.domain.service;

/**
 * Retry leg of the picture-text semantic channel. Pictures transcribed
 * before their document's chapter chunks landed produced no candidates in
 * the at-transcribe pass, and nothing re-swept them — this leg re-discovers
 * those documents from the ledger and replays the matching against the now
 * complete chapter plane. Discovery is a query, not a call-site hook
 * (anchor direct-link scanner precedent); the business body is unconditional
 * and the cron switch lives only on the scheduler wrapper.
 */
public interface ImageMatchRescanService {

    /**
     * Sweeps at most {@code limit} candidate documents: every pending
     * transcribed picture of a candidate goes through the existing semantic
     * matcher, which still lets the core ledger door re-decide the
     * confidence floor — no matching rule is decided twice on this side.
     * One poisoned document never aborts the rest of the sweep.
     *
     * @param limit per-run document cap (from the scheduler's config key)
     * @return number of documents the sweep covered successfully
     */
    int rescanOnce(int limit);
}
