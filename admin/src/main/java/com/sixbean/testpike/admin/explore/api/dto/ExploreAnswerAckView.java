package com.sixbean.testpike.admin.explore.api.dto;

/**
 * Outcome of an answer submission, mirrored from the core answer door.
 *
 * @param session    the session state after the submission
 * @param dispatched true when this call resumed the loop and owns the one
 *                   dispatch for the answer; a replay of the same answer
 *                   answers false, so a double press never starts a second
 *                   round
 */
public record ExploreAnswerAckView(ExploreSessionView session, boolean dispatched) {
}
