package com.sixbean.testpike.admin.cluster.api.dto;

import java.time.LocalDateTime;


public record ClusterComponentView(
        Long id,
        String nodeId,
        String componentFamily,
        String currentVersion,
        String targetVersion,
        String requirement,
        String supportState, String stateReason, String source,
        LocalDateTime reportedAt, String homepageUrl,
        /** Consecutive landings where the host still reported the old version running. */
        Integer startupFailureStreak,
        /** Set when the new version is parked pending confirmation; null otherwise. */
        LocalDateTime pendingConfirmationAt) {
}
