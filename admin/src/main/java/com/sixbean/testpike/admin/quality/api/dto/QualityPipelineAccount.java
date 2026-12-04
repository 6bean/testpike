package com.sixbean.testpike.admin.quality.api.dto;

/**
 * One pipeline quality account as the user plane serves it.
 *
 * <p>The state travels as the plain machine word (ok / no data / awaiting a
 * producing feature) so the page maps it through its own language files and this
 * plane never invents a second verdict about the number.
 */
public record QualityPipelineAccount(String metric,
                                     Double value,
                                     Long numerator,
                                     Long denominator,
                                     Long sampleSize,
                                     String unit,
                                     String state,
                                     String source) {
}
