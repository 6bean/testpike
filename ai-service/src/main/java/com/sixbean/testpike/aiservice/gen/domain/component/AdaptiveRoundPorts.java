package com.sixbean.testpike.aiservice.gen.domain.component;

import java.util.List;

/**
 * Outside doors of the adaptive round loop. Each door has exactly one real
 * implementation elsewhere (supervisor model, the existing dispatch surface,
 * the core cost budget guard); the loop only sequences them, so no second
 * dispatch face, model call path or budget judgement is built here (R40).
 */
public interface AdaptiveRoundPorts {

    /** Target type of an API request set; the only target channel open now. */
    String TARGET_API = "api";

    /** Target type of a page flow; named so the honest absence is explicit. */
    String TARGET_UI = "ui";

    /**
     * Ask the supervisor model for the next proposal, given the target type,
     * the seed scenario, the acceptance criteria to cover, and the evidence of
     * the rounds already run (empty on round 1).
     */
    String propose(long projectId, int roundNo, String targetType, String seedScenario,
                   String acceptanceCriteria, List<AdaptiveRoundEvent> priorRounds);

    /**
     * Execute one proposal against the target through the existing dispatch
     * surface and classify the answer with the existing classifier.
     */
    AdaptiveRoundAnswer probe(long projectId, String proposal);

    /**
     * Budget gate consulted before every round; a refusal ends the batch
     * before any model or target call happens for that round.
     */
    boolean allowsRound(long projectId, int roundNo);
}
