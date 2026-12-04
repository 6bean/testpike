package com.sixbean.testpike.core.quality.api.dto;

/**
 * One aggregated quality account of the AI pipeline.
 *
 * <p>The row carries numbers plus the ledger it was read from and never a
 * screen sentence: wording belongs to the caller's language files, so the same
 * account reads identically in every surface. Rate rows fill both
 * {@code numerator} and {@code denominator} next to the headline percentage so
 * a reader can see how thin the sample is instead of trusting a bare ratio.
 *
 * @param metric stable machine key the surface maps to its own wording
 * @param value headline number; percentage rows are 0..100, rounded to two decimals
 * @param numerator rate numerator, {@code null} when the account is not a rate
 * @param denominator rate denominator, {@code null} when the account is not a rate
 * @param sampleSize ledger rows (or groups) the number was built from
 * @param unit one of {@code percent}, {@code count}, {@code currency}
 * @param state whether the account answers with a number at all
 * @param source ledger or read the number came from, so the claim can be checked
 */
public record QualityAccountRow(String metric,
                                Double value,
                                Long numerator,
                                Long denominator,
                                Long sampleSize,
                                String unit,
                                QualityAccountState state,
                                String source) {

    public static final String UNIT_PERCENT = "percent";
    public static final String UNIT_COUNT = "count";
    public static final String UNIT_CURRENCY = "currency";

    /** Unit for request-latency accounts, measured in milliseconds. */
    public static final String UNIT_MILLIS = "millis";

    /** A rate account built from a counted numerator over a counted denominator. */
    public static QualityAccountRow rate(String metric, long numerator, long denominator,
                                         String source) {
        return new QualityAccountRow(metric,
                denominator > 0 ? round(numerator * 100.0d / denominator) : null,
                numerator, denominator, denominator, UNIT_PERCENT,
                denominator > 0 ? QualityAccountState.OK : QualityAccountState.NO_DATA,
                source);
    }

    /** A mean account built over a sample whose rows are counted separately. */
    public static QualityAccountRow mean(String metric, Double average, long sampleSize,
                                         String source) {
        return new QualityAccountRow(metric, average == null ? null : round(average),
                null, null, sampleSize, UNIT_PERCENT,
                sampleSize > 0 && average != null ? QualityAccountState.OK : QualityAccountState.NO_DATA,
                source);
    }

    /** A plain amount account (money or a call count) with no ratio behind it. */
    public static QualityAccountRow amount(String metric, double amount, String unit,
                                           long sampleSize, String source) {
        return new QualityAccountRow(metric, round(amount), null, null, sampleSize, unit,
                sampleSize > 0 ? QualityAccountState.OK : QualityAccountState.NO_DATA, source);
    }

    /** An account whose producing feature has not landed yet. */
    public static QualityAccountRow awaiting(String metric, String source) {
        return new QualityAccountRow(metric, null, null, null, 0L, UNIT_PERCENT,
                QualityAccountState.AWAITING_SOURCE, source);
    }

    private static double round(double raw) {
        return Math.round(raw * 100.0d) / 100.0d;
    }
}
