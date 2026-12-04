package com.sixbean.testpike.admin.quality.api.dto;

/**
 * One month bucket of one quality account as the user plane serves it.
 *
 * <p>The mirror of the core read keeps plain machine words: the page maps
 * {@code metric} and {@code unit} through its own language files.
 */
public record QualityTrendPoint(String month,
                                String metric,
                                Double value,
                                Long numerator,
                                Long denominator,
                                Long sampleSize,
                                String unit) {
}
