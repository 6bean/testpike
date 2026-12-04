package com.sixbean.testpike.core.defects.api.dto;

/**
 * Snapshot of the plan currently linked to a defect (all fields nullable when
 * the defect was never retested).
 *
 * @param planId     retest plan id
 * @param planName   plan name
 * @param planStatus plan status code
 */
public record DefectRetestPlanLink(Long planId, String planName, Integer planStatus) {
}
