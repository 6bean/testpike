package com.sixbean.testpike.admin.repair.api.dto;

/**
 * One process step of a case's script-repair face as echoed by the core event
 * tail (admin mirror of the core ledger row). {@code cursor} is the strictly
 * increasing ledger row id, so replaying the last seen cursor returns exactly
 * the same window; {@code level} is one of the viewer's filter values
 * (thinking / step / error / ask); {@code detail} carries the machine-readable
 * part (the question card body on ask frames, the answer on the resume frame);
 * {@code landedAt} is the ISO local timestamp string.
 */
public record ScriptRepairEventView(
        long cursor,
        String level,
        String summary,
        String detail,
        String landedAt) {
}
