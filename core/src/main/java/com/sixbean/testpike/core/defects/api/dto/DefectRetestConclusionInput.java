package com.sixbean.testpike.core.defects.api.dto;

/**
 * One retest conclusion submitted from the defect detail drawer.
 *
 * @param conclusion 1 = still reproducible, 2 = fixed, 3 = inconclusive
 * @param version    defect version the drawer was opened with (required for the
 *                   fixed path, which flows through the defect state machine)
 * @param reason     conclusion note; required when the defect is closed as fixed
 * @param evidence   optional evidence pointer (log link, screenshot, batch id)
 */
public record DefectRetestConclusionInput(int conclusion, Integer version,
                                          String reason, String evidence) {
}
