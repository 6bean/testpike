package com.sixbean.testpike.core.trace.api.dto;

import java.util.List;

/**
 * Outcome of one trace search call.
 *
 * @param hits matched rows, newest first, at most the configured row cap
 * @param note honesty line describing the searched scope, the preview rule
 * and any segment that was deliberately left out (scan cap, missing
 * account for dialog frames)
 */
public record TraceSearchResult(List<TraceSearchHit> hits, String note) {
}
