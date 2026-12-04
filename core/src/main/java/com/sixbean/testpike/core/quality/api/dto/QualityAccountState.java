package com.sixbean.testpike.core.quality.api.dto;

/**
 * Whether one pipeline quality account can currently answer with a number.
 *
 * <p>The dashboard shows every account row even when the number is missing, so a
 * reader can tell "this stage has no rows yet" apart from "this stage is not
 * measured by the platform". Only two of the three states mean something was
 * wrong with the data; the third one names a capability the platform does not
 * have yet, which must never be dressed up as a zero.
 */
public enum QualityAccountState {

    /** The account read answered with rows and the number is comparable. */
    OK,

    /** The account read reached its ledger but found no rows in scope. */
    NO_DATA,

    /** The producing feature is not in the platform yet, so no number is claimed. */
    AWAITING_SOURCE
}
