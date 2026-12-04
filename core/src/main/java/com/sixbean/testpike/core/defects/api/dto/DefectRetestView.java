package com.sixbean.testpike.core.defects.api.dto;

import java.util.List;

/**
 * Defect retest read face: the batch currently linked to the defect plus the
 * archived conclusion timeline.
 *
 * @param defectId   defect row id
 * @param planId     linked retest plan id, null when never initiated
 * @param planName   linked plan name, null when never initiated
 * @param planStatus plan status (1 draft / 2 published / 3 running / 4 done /
 *                   5 cancelled), null when never initiated
 * @param reused     true when the call returned an in-flight batch instead of
 *                   creating a second one
 * @param history    conclusion timeline, newest first (capped)
 * @param message    plain-language next-step note for the drawer
 */
public record DefectRetestView(long defectId, Long planId, String planName,
                               Integer planStatus, boolean reused,
                               List<DefectRetestEntryView> history, String message) {
}
