package com.sixbean.testpike.aiservice.tool.domain.component;

import com.sixbean.testpike.aiservice.gen.infrastructure.remote.CoreGateway;
import org.springframework.stereotype.Component;

/**
 * Empty-result convergence bar resolver (dialog loop guard set ): reads the
 * K8 key {@code ai.tool.empty-result-converge.max} once per run, at the point
 * {@link EmptyResultConvergeGuard} is built.
 * <p>An absent, blank, unparsable or out-of-range row falls back to the
 * shipped bar (two consecutive empty results) - same broken-config posture as
 * the sibling policy keys; the value authority stays on the core write side,
 * so a hot update lands on the next run.
 */
@Component
public class EmptyResultConvergePolicy {

    /** K8 key name, single-sourced from the guard constant (no drift). */
    public static final String KEY = EmptyResultConvergeGuard.KEY_MAX;

    private final CoreGateway coreGateway;

    public EmptyResultConvergePolicy(CoreGateway coreGateway) {
        this.coreGateway = coreGateway;
    }

    /** Consecutive empty results tolerated before the turn converges. */
    public int max() {
        String raw = coreGateway.getSysConfig(KEY);
        if (raw == null || raw.isBlank()) {
            return EmptyResultConvergeGuard.DEFAULT_MAX;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed < 1 || parsed > 10) {
                return EmptyResultConvergeGuard.DEFAULT_MAX;
            }
            return parsed;
        } catch (NumberFormatException junk) {
            return EmptyResultConvergeGuard.DEFAULT_MAX;
        }
    }
}
