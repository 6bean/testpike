package com.sixbean.testpike.aiservice.trace.infrastructure.remote;

import java.util.List;

/**
 * Answer of one trace search call: bounded previews plus the honesty note the
 * core door wrote (searched scope, scan cap, skipped segment). The note is
 * forwarded to the model verbatim — it is the only place that can tell a real
 * empty result apart from a deliberately narrowed one.
 *
 * @param hits matched rows, newest first
 * @param note honesty line of the searched scope
 */
public record TraceSearchReply(List<TraceSearchHitView> hits, String note) {

    /** Non-null view of the rows (a door answer without hits is an empty set). */
    public List<TraceSearchHitView> rows() {
        return hits == null ? List.of() : hits;
    }
}
