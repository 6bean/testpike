package com.sixbean.testpike.mockserver.domain.component;

import com.sixbean.testpike.common.mock.MockMissPolicies;

import java.time.LocalDateTime;

/**
 * One space's pinned snapshot: the parsed rule index plus the serving identity
 * of the same snapshot generation (space row id, owning project, open cassette
 * box, gated proxy target, chaos dial, miss ladder).
 * <p>Content fields are immutable — a content drift builds a whole new pin and
 * swaps it in, so a request never sees rules from one generation paired with a
 * proxy target from another. Only the confirmation heartbeat (last success,
 * failure streak, last error) mutates in place.
 */
public final class SpacePin {

    private final String spaceKey;
    private final String version;
    private final Long spaceId;
    private final Long projectId;
    private final Long activeRecordingId;
    private final String proxyTargetUrl;
    private final String missPolicy;
    private final int chaosPercent;
    private final MockRuleIndex index;

    private volatile LocalDateTime lastSuccessAt;
    private volatile int consecutiveFailures;
    private volatile String lastError;

    public SpacePin(String spaceKey, String version, Long spaceId, Long projectId,
                    Long activeRecordingId, String proxyTargetUrl, String missPolicy,
                    int chaosPercent, MockRuleIndex index, LocalDateTime lastSuccessAt) {
        this.spaceKey = spaceKey;
        this.version = version;
        this.spaceId = spaceId;
        this.projectId = projectId;
        this.activeRecordingId = activeRecordingId;
        this.proxyTargetUrl = proxyTargetUrl;
        this.missPolicy = missPolicy == null ? MockMissPolicies.DEFAULT_POLICY : missPolicy;
        this.chaosPercent = chaosPercent;
        this.index = index;
        this.lastSuccessAt = lastSuccessAt;
    }

    public String spaceKey() {
        return spaceKey;
    }

    public String version() {
        return version;
    }

    public Long spaceId() {
        return spaceId;
    }

    public Long projectId() {
        return projectId;
    }

    public Long activeRecordingId() {
        return activeRecordingId;
    }

    public String proxyTargetUrl() {
        return proxyTargetUrl;
    }

    public String missPolicy() {
        return missPolicy;
    }

    public int chaosPercent() {
        return chaosPercent;
    }

    public MockRuleIndex index() {
        return index;
    }

    public LocalDateTime lastSuccessAt() {
        return lastSuccessAt;
    }

    public int consecutiveFailures() {
        return consecutiveFailures;
    }

    public String lastError() {
        return lastError;
    }

    /** Confirm the same content version is still the served truth. */
    void markHealthy() {
        this.lastSuccessAt = LocalDateTime.now();
        this.consecutiveFailures = 0;
        this.lastError = null;
    }

    /** Remember a failed poll; the held content is never dropped. */
    void markFailure(String reason) {
        this.consecutiveFailures++;
        this.lastError = reason;
    }

    /** Stale = the pin could not be confirmed on recent polls. */
    public boolean isStale(long stalenessWarnSeconds) {
        if (consecutiveFailures > 0) {
            return true;
        }
        return lastSuccessAt == null
                || lastSuccessAt.plusSeconds(stalenessWarnSeconds).isBefore(LocalDateTime.now());
    }
}
