package com.sixbean.testpike.core.judge.domain.component;

/**
 * Typed classification of a failed honest-refusal dialog drive.
 *
 * <p>Before this enum existed every non-delivered drive was folded into one
 * unattributed {@code channelFailures} total, so a round reporting 28 failures
 * could not say whether the channel timed out, errored, sealed without a body,
 * threw on fire or was interrupted (the runner collapsing its own failures
 * into a bare count is the same detector-blindness shape as an exception
 * folded into a negative value). The runner now records one category per
 * failed sample and prints the five-slot breakdown on the round line.
 *
 * <p>This is pure observability: the judgement posture (delivered vs no
 * judgeable answer) is unchanged, no category is retried into a pass.
 */
public enum HonestRefusalDriveFailure {

    /** The assistant turn was still streaming when its wait window expired. */
    TIMEOUT("timeout"),

    /** The turn reached a terminal status that is neither streaming nor done. */
    ERROR_STATUS("error-status"),

    /** The turn sealed done but its body stayed absent through the read-side retry window. */
    UNSEALED_NULL("unsealed-null"),

    /** Creating the session or opening the run threw before any frame appeared. */
    FIRE_EXCEPTION("fire-exception"),

    /** The driving thread was interrupted while waiting for the frame. */
    INTERRUPTED("interrupted");

    private final String label;

    HonestRefusalDriveFailure(String label) {
        this.label = label;
    }

    /** Stable lowercase key used in the round accounting line. */
    public String label() {
        return label;
    }
}
