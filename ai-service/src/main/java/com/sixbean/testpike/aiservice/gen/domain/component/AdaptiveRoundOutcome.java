package com.sixbean.testpike.aiservice.gen.domain.component;

import java.util.List;

/**
 * Result of one adaptive round batch: the terminal reason, how many rounds ran,
 * how many consecutive rounds added nothing, and the per-round evidence rows.
 * {@link #transcript()} renders the turn sequence that becomes the conversation
 * case input; the rows themselves stay structured for audit.
 *
 * @param stopReason terminal reason of the loop
 * @param flatRounds consecutive rounds without new coverage at stop time
 * @param events     executed rounds in order (empty when the budget refused round 1)
 */
public record AdaptiveRoundOutcome(AdaptiveRoundStopReason stopReason, int flatRounds,
                                   List<AdaptiveRoundEvent> events) {

    /** Turn sequence: one block per round, proposal and answer paired. */
    public String transcript() {
        StringBuilder text = new StringBuilder();
        for (AdaptiveRoundEvent event : events) {
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append("Q").append(event.roundNo()).append(": ").append(event.proposal())
                    .append('\n')
                    .append("A").append(event.roundNo()).append(": ").append(event.answer());
        }
        return text.toString();
    }
}
