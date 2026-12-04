package com.sixbean.testpike.core.behavior.api.dto;

/**
 * One pinned entry inside a golden annotation pack .
 * {@code sourceId} points at the original requirement / case row at build
 * time (historical reference, not a live join), {@code title} keeps the raw
 * title as it was then and {@code normalizedTitle} stores the scorer's
 * comparison form used for the pack digest.
 *
 * @param entryKind requirement or case
 * @param sourceId original row id captured at build time
 * @param title raw title as the live row carried it
 * @param normalizedTitle scorer-normalized form used in the digest
 */
public record GoldenPackItemRow(String entryKind, long sourceId, String title, String normalizedTitle) {
}
