package com.sixbean.testpike.admin.quality.api.dto;

/**
 * One quality alert as the user plane serves it.
 *
 * <p>The verdict travels as the plain machine word (OK / BREACH / NO_DATA)
 * under the same component name the core row uses, so the mirror deserialises
 * one-for-one and the page maps it through its own language files; this plane
 * never invents a second judgement about the number.
 */
public record QualityAlertEntry(String metric,
                                String floorKey,
                                Double floorValue,
                                Double actual,
                                String state,
                                String source) {
}
