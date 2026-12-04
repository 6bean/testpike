package com.sixbean.testpike.core.behavior.api.dto;

/**
 * Change-watch view of the golden pipeline axis :
 * the live fingerprint of the three replay inputs (released template rows,
 * effective model route, platform build stamp) next to the digest stored on
 * the newest recorded pipeline verdict. needsReplay is true while the two
 * differ — including the never-replayed case (null digest) — so a dashboard
 * or the auto-replay dispatch reads one deterministic boolean instead of
 * re-deriving the comparison itself.
 *
 * @param domain watched pipeline domain
 * @param name watched pipeline name
 * @param currentFingerprint sha-256 hex of the live replay-input fingerprint
 * @param lastReplayDigest digest stored on the newest pipeline verdict, null when never replayed
 * @param needsReplay true when inputs changed since the last recorded replay
 */
public record GoldenPipelineWatchView(
        String domain,
        String name,
        String currentFingerprint,
        String lastReplayDigest,
        boolean needsReplay) {
}
