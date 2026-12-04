package com.sixbean.testpike.aiservice.tool.domain.component;

/**
 * One sample's drift pair for the intent-selection axis: the normalized
 * selection digest produced by each side. Both sides are digests of the same
 * canonical form (tool name plus canonical argument AST), so an unequal pair
 * means the two sides selected differently — never that formatting differed.
 *
 * @param sampleKey       golden sample id as text (join key on the core ledger)
 * @param controlDigest   control side selection digest
 * @param candidateDigest candidate side selection digest
 */
public record ToolSelectionPair(String sampleKey, String controlDigest, String candidateDigest) {
}
