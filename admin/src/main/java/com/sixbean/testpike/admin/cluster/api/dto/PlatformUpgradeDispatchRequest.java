package com.sixbean.testpike.admin.cluster.api.dto;

/**
 * Dispatch input for the platform self-upgrade command (management bridge).
 * <p>The bridge forwards verbatim; target-type rules, the mandatory version pin
 * and the in-flight join (repeated clicks return the live command instead of
 * queueing a second run) are all single-sourced in the core enqueue gate, so
 * this DTO carries no extra verdict fields (red line 6, R40).
 *
 * @param targetTokenId enrollment-token row id of the host to upgrade
 *     (platform upgrades are consumed by the host service-agent only).
 * @param targetVersion pinned release version to move the host to
 *     (blank values are rejected core-side with a readable reason).
 */
public record PlatformUpgradeDispatchRequest(Long targetTokenId, String targetVersion) {
}
