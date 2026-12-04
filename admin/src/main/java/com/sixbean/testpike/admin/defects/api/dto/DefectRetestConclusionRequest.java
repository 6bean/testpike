package com.sixbean.testpike.admin.defects.api.dto;

/**
 * One retest conclusion submitted from the defect detail drawer.
 *
 * @param conclusion 1 = still reproducible, 2 = fixed, 3 = inconclusive
 * @param version    defect version the drawer was opened with (required when the
 *                   defect is closed as fixed, since that path moves its status)
 * @param reason     conclusion note; required for the fixed path
 * @param evidence   optional evidence pointer (log link, screenshot, batch id)
 */
public record DefectRetestConclusionRequest(int conclusion, Integer version,
                                            String reason, String evidence) {
}
