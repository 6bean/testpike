package com.sixbean.testpike.aiservice.gen.domain.component;

import java.util.List;

/**
 * Evidence row for one executed adaptive round: the supervisor proposal, the
 * target answer with its failure class, and the coverage verdict measured on
 * that answer. The row is the traceable anchor a produced conversation case
 * carries, so a replay can rebuild every turn without asking a model again.
 *
 * @param roundNo     1-based round ordinal
 * @param proposal    supervisor proposal sent to the target this round
 * @param answer      target answer text used for the coverage verdict
 * @param classification failure class of the dispatch (see {@link AdaptiveRoundAnswer})
 * @param coveredCount criteria covered by the answer (single coverage source)
 * @param uncovered   criteria still uncovered after this round
 */
public record AdaptiveRoundEvent(int roundNo, String proposal, String answer,
                                 String classification, int coveredCount,
                                 List<String> uncovered) {
}
