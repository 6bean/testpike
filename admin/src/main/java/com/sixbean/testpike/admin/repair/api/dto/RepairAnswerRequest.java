package com.sixbean.testpike.admin.repair.api.dto;

/**
 * Operator answer to the clarification card a script-repair exit landed on.
 *
 * <p>The operator is never taken from the body: the controller forces the
 * logged-in user, so one operator cannot book an answer on behalf of another.
 */
public record RepairAnswerRequest(Long caseId, String answer) {
}
