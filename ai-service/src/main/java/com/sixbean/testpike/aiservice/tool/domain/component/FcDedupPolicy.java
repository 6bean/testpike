package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * Same-call replay switch (dialog loop guard set ①): resolves the K8 key
 * {@code ai.tool.fc-dedup.enabled} at the point {@link SameCallReplayGuard}
 * is built for a run.
 * <p>Ships enabled (AI features default on): the guard only replays results
 * the same run already produced, so turning it on removes duplicate outbound
 * calls and never changes an answer. Only an explicit off spelling switches
 * replay off; an unreadable or blank row falls back to enabled — same
 * broken-config posture as the sibling policy keys, and the value authority
 * stays on the core write side.
 */
@Component
public class FcDedupPolicy {

    /** K8 key name, single-sourced from the guard constant (no drift). */
    public static final String KEY = SameCallReplayGuard.KEY_ENABLED;

    /** Explicit off spellings (everything else, including junk, stays on). */
    private static final Set<String> OFF_VALUES = Set.of("0", "false", "off");

    private final CoreGateway coreGateway;

    public FcDedupPolicy(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    /** Whether this run mounts the same-call replay guard. */
    public boolean enabled() {
        String raw = coreGateway.getSysConfig(KEY);
        return raw == null || !OFF_VALUES.contains(raw.trim().toLowerCase(Locale.ROOT));
    }
}
