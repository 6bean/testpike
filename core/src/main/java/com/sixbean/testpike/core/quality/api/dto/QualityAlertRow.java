package com.sixbean.testpike.core.quality.api.dto;

/**
 * One alert row of the quality pipeline read.
 *
 * <p>The row states the number, the floor it was compared against and the
 * existing key or rule that owns that floor; the wording on screen is mapped
 * from {@code metric} by the caller's language files, so the same alert reads
 * identically on every surface and this plane never invents a second verdict.
 *
 * @param metric stable machine key of the account being alerted about
 * @param floorKey config key holding the floor, or the name of the existing
 *        judgement rule when the floor is not a config value
 * @param floorValue floor as a percentage number, {@code null} when the rule
 *        has no single number to show
 * @param actual current-month value of the account, {@code null} without sample
 * @param state machine verdict computed from the existing floor / flag
 * @param source ledger and rule the numbers came from, so the claim is checkable
 */
public record QualityAlertRow(String metric,
                              String floorKey,
                              Double floorValue,
                              Double actual,
                              QualityAlertState state,
                              String source) {
}
