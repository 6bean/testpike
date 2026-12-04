package com.sixbean.testpike.aiservice.gen.domain.component;

/**
 * One target answer collected during an adaptive round: the observable answer
 * text the coverage checker reconciles against, plus the failure class the
 * shared classification face assigned to the dispatch (never re-derived here).
 *
 * @param answerText    observable answer summary (response body excerpt, page
 *                      state summary) as handed back by the dispatch surface
 * @param classification failure class produced by the existing classifier
 *                       (success / business refusal / transport error /
 *                       timeout) — carried as evidence, not judged here
 */
public record AdaptiveRoundAnswer(String answerText, String classification) {
}
