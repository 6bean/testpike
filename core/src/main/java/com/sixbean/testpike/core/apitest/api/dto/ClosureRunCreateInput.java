package com.sixbean.testpike.core.apitest.api.dto;

/**
 * Creation input for a dependency-closure run: one target request plus the
 * earlier hops that produce the pool keys it references.
 *
 * @param collectionId target collection (404 if missing)
 * @param envId environment profile; must belong to the collection's project
 * @param name optional label for the run-set ledger row
 * @param interruptionMode one of STOP_ON_ASSERT_FAIL / CONTINUE_AND_SUMMARY /
 * CHAIN_DEP_ONLY (same form domain as a whole-collection run)
 * @param requestId the request the user wants to run; the closure is computed
 * from the collection's dependency graph (never supplied by the client)
 */
public record ClosureRunCreateInput(Long collectionId, Long envId, String name,
                                    String interruptionMode, Long requestId) {
}
