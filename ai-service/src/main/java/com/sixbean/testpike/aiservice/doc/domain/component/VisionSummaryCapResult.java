package com.sixbean.testpike.aiservice.doc.domain.component;

import java.util.List;

/**
 * Verdict of the per-section quota pass over a prototype summary card.
 * Carries the card text that may enter the chunk chain plus the names of the
 * sections that were cut in place and those that fell out of the total quota,
 * so the caller can announce every loss instead of shipping a silently
 * shortened card.
 *
 * @param text              card text with per-section cuts and a named total-quota note
 * @param truncatedSections titles of sections cut inside their own quota
 * @param droppedSections   titles of trailing sections removed by the total quota
 */
public record VisionSummaryCapResult(String text, List<String> truncatedSections,
                                     List<String> droppedSections) {

    public VisionSummaryCapResult {
        truncatedSections = List.copyOf(truncatedSections);
        droppedSections = List.copyOf(droppedSections);
    }

    /** True when any section was cut or dropped. */
    public boolean truncated() {
        return !truncatedSections.isEmpty() || !droppedSections.isEmpty();
    }

    /** Card that passed every quota untouched. */
    public static VisionSummaryCapResult untouched(String text) {
        return new VisionSummaryCapResult(text, List.of(), List.of());
    }
}
