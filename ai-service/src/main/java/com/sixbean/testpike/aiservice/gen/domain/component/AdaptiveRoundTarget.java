package com.sixbean.testpike.aiservice.gen.domain.component;

/**
 * The single door the adaptive loop uses to execute one proposal against the
 * target. Its real implementation must ride the existing dispatch surface
 * (core draft-run entry plus the executor lane) and the existing failure
 * classifier, so no second dispatch face and no second judgement source are
 * built (R40). It is a separate door because the proposal side (supervisor
 * model) and the target side have different dependencies and different
 * failure classes.
 */
@FunctionalInterface
public interface AdaptiveRoundTarget {

    /**
     * Execute one proposal and hand back the observable answer with the
     * failure class assigned by the shared classifier.
     *
     * @param projectId project anchor used for routing and ownership checks
     * @param proposal  supervisor turn text
     * @return observable answer plus its classification
     */
    AdaptiveRoundAnswer probe(long projectId, String proposal);
}
