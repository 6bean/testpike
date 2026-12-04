package com.sixbean.testpike.core.quality.api.dto;

/**
 * One month bucket of one quality account.
 *
 * <p>The point travels with its numerator, denominator and sample size so the
 * surface can show how thin a month is instead of trusting a bare ratio. A
 * month without rows keeps a null value rather than a fake zero.
 */
public record QualityTrendPoint(String month,
                                String metric,
                                Double value,
                                Long numerator,
                                Long denominator,
                                Long sampleSize,
                                String unit) {

    /** A rate bucket: numerator over denominator, both counted, never judged. */
    public static QualityTrendPoint rate(String month, String metric, long numerator, long denominator) {
        return new QualityTrendPoint(month, metric,
                denominator > 0 ? round(numerator * 100.0d / denominator) : null,
                numerator, denominator, denominator, QualityAccountRow.UNIT_PERCENT);
    }

    /** An amount bucket (money, calls, milliseconds) over a counted sample. */
    public static QualityTrendPoint amount(String month, String metric, double amount,
                                           long sampleSize, String unit) {
        return new QualityTrendPoint(month, metric, round(amount), null, null, sampleSize, unit);
    }

    private static double round(double raw) {
        return Math.round(raw * 100.0d) / 100.0d;
    }
}
