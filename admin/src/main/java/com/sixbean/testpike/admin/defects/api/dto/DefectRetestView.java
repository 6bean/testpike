package com.sixbean.testpike.admin.defects.api.dto;

import java.util.List;

/**
 * Defect retest read face forwarded to the detail drawer: the batch currently
 * linked to the defect plus the archived conclusion timeline.
 *
 * @param defectId   defect row id
 * @param planId     linked retest plan id, null when never initiated
 * @param planName   linked plan name, null when never initiated
 * @param planStatus plan status code, null when never initiated
 * @param reused     true when an in-flight batch was returned instead of a new one
 * @param history    conclusion timeline, newest first
 * @param message    next-step note for the drawer
 */
public record DefectRetestView(long defectId, Long planId, String planName,
                               Integer planStatus, boolean reused,
                               List<DefectRetestEntryView> history, String message) {
}
