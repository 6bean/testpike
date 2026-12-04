package com.sixbean.testpike.core.defects.api.dto;

/**
 * One archived retest conclusion shown on the defect detail timeline.
 *
 * @param conclusion   1 = still reproducible, 2 = fixed, 3 = inconclusive
 * @param planId       retest plan the conclusion was drawn from (null when the
 *                     defect has no linked batch)
 * @param planName     plan name at conclusion time, kept verbatim
 * @param reason       conclusion note
 * @param evidence     optional evidence pointer
 * @param operatorName author display name at conclusion time
 * @param at           conclusion time, yyyy-MM-dd HH:mm:ss
 */
public record DefectRetestEntryView(int conclusion, Long planId, String planName,
                                    String reason, String evidence,
                                    String operatorName, String at) {
}
