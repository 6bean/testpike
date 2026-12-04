package com.sixbean.testpike.admin.apitest.api.dto;

/**
 * Admin mirror of core ClosureRunCreateInput: launch one request together with
 * its dependency closure. Field names are the wire contract with
 * /internal/apitest/run-sets/closure-runs.
 *
 * @param collectionId target collection (404 if missing)
 * @param envId environment profile; cross-project 400 guarded in core
 * @param name optional ledger label
 * @param interruptionMode STOP_ON_ASSERT_FAIL / CONTINUE_AND_SUMMARY / CHAIN_DEP_ONLY
 * @param requestId the request the user wants to run (closure computed in core)
 */
public record RunSetClosureRunRequest(Long collectionId, Long envId, String name,
                                      String interruptionMode, Long requestId) {
}
