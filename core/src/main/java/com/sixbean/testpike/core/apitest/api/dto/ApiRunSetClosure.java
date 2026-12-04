package com.sixbean.testpike.core.apitest.api.dto;

import java.util.List;

/**
 * Minimal dependency closure of one request inside a collection: the earlier
 * hops that must run first so every referenced pool key has a producer.
 * <p>The rows reuse the launch-preview shape ({@link ApiRunSetPreviewStep}) so
 * the page renders the chain with the same component as the sequence card and
 * never re-parses {@code {{VAR:...}}} itself.
 *
 * @param collectionId collection the target belongs to
 * @param requestId the request the user asked to run on its own
 * @param predecessors earlier producing hops in tree order (the extra runs)
 * @param missingKeys referenced keys with no earlier producer and no pool value
 * (they cannot be closed from inside the collection — the page must say so)
 * @param extraRuns how many additional interfaces this one-click will run
 */
public record ApiRunSetClosure(long collectionId, long requestId,
                               List<ApiRunSetPreviewStep> predecessors,
                               List<String> missingKeys, int extraRuns) {
}
