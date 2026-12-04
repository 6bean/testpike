package com.sixbean.testpike.aiservice.tool.domain.component;

/**
 * A round that ended on a clarification card instead of an answer: the card
 * body as the model produced it plus the step the pause stopped at. The
 * caller parks its work item on this payload — reading the answer back from a
 * second side channel would let the parked run continue on a guess.
 */
public record ClarifyAsk(String argumentsJson, int stepSeq) {
}
