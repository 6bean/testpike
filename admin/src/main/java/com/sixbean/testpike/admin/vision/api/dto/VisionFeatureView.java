package com.sixbean.testpike.admin.vision.api.dto;

/**
 * Registry row of one vision face: what it analyses, which prompt family it
 * reads, and how it can be re-run.
 *
 * @param feature        face token
 * @param targetType     business object kind the face analyses
 * @param promptFamily   prompt template family the face reads
 * @param rerunnable     true when the face has a working re-run door
 * @param rerunMode      dispatch (walks an existing door) or none
 * @param doorOrReasonKey door token when re-runnable, reason key otherwise
 */
public record VisionFeatureView(String feature, String targetType, String promptFamily,
                                boolean rerunnable, String rerunMode, String doorOrReasonKey) {
}
