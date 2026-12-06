package com.sixbean.testpike.core.aichat.api.dto;

/**
 * One card-side confirmation of an ambiguous reference token: the raw token
 * exactly as listed in the draft's {@code refCandidates} snapshot plus the
 * canonical {@code {{NS:key}}} form chosen from that snapshot's proposal set.
 * The server validates the choice against the stored snapshot before writing,
 * so a stale or crafted card can never invent a reference form.
 */
public record ReferenceConfirmationForm(String token, String canonical) {
}
