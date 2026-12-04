package com.sixbean.testpike.core.explore.api.dto;

/**
 * One answer to a clarification question the exploration loop parked on.
 *
 * @param answer      the chosen option text or the free-form answer (required)
 * @param slot        the missing slot the question asked about (optional)
 * @param optionIndex zero-based index of the chosen option (optional; kept so
 *                    the loop can prefer the structured value over free text)
 */
public record ExploreAnswerInput(String answer, String slot, Integer optionIndex) {
}
