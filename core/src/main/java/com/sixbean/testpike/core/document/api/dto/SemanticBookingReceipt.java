package com.sixbean.testpike.core.document.api.dto;

/**
 * Receipt of one semantic-candidate booking batch. Every count is reported
 * back to the retrieval leg so a silent no-op never looks like a success:
 * {@code booked} rows newly wait in the confirmation queue,
 * {@code belowFloor} candidates were refused by the hot confidence floor and
 * wrote nothing, {@code alreadyBooked} pairs were already in the ledger
 * (replay-safe), and {@code rejected} pairs belong to another document or a
 * decided row the leg may not overwrite.
 */
public record SemanticBookingReceipt(int booked, int belowFloor, int alreadyBooked, int rejected) {

    public static SemanticBookingReceipt empty() {
        return new SemanticBookingReceipt(0, 0, 0, 0);
    }
}
