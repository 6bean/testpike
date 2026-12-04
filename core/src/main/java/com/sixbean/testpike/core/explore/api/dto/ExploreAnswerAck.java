package com.sixbean.testpike.core.explore.api.dto;

/**
 * Outcome of an answer submission.
 *
 * @param session    session state after the submission
 * @param dispatched true when this call resumed the loop and therefore owns
 *                   the one dispatch for the answer; a replay of the same
 *                   answer answers false so a double click never starts a
 *                   second round
 */
public record ExploreAnswerAck(ExploreSessionView session, boolean dispatched) {
}
