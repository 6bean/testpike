package com.sixbean.testpike.admin.explore.api.dto;

/**
 * One answer to a clarification question the exploration loop parked on.
 *
 * <p>The admin face forwards this record as-is to the core answer door: the
 * field names are the contract, so no second mapping layer exists.</p>
 *
 * @param answer      the chosen option text or the free-form answer (required)
 * @param slot        the missing slot the question asked about (optional)
 * @param optionIndex zero-based index of the chosen option (optional; core
 *                    prefers the structured value over free text when present)
 */
public record ExploreAnswerInput(String answer, String slot, Integer optionIndex) {
}
