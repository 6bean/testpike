package com.sixbean.testpike.admin.aichat.api.dto;

/**
 * One card-side confirmation of an ambiguous reference token (mirrors the
 * core wire shape): the raw token exactly as listed in the draft's candidate
 * snapshot plus the canonical {{NS:key}} form chosen from that snapshot's
 * proposals. The server validates the choice against the stored snapshot
 * before writing, so a stale or crafted card cannot invent a reference form.
 */
public record ReferenceConfirmationForm(String token, String canonical) {
}
