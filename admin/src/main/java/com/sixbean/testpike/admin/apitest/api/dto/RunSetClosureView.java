package com.sixbean.testpike.admin.apitest.api.dto;

import java.util.List;

/**
 * Admin mirror of core ApiRunSetClosure (dependency closure of one request).
 * Field names lock the wire contract with the core internal endpoint — the page
 * renders predecessors with the same card row as the launch preview.
 *
 * @param collectionId collection the target belongs to
 * @param requestId the request the user asked to run on its own
 * @param predecessors earlier producing hops in tree order
 * @param missingKeys referenced keys no earlier hop produces and the pool lacks
 * @param extraRuns how many additional interfaces the one-click will run
 */
public record RunSetClosureView(long collectionId, long requestId,
                                List<RunSetPreviewStepView> predecessors,
                                List<String> missingKeys, int extraRuns) {
}
