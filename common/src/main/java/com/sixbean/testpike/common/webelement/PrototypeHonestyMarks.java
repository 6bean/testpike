package com.sixbean.testpike.common.webelement;

/**
 * Honesty-mark literal for ledger references whose target element has never
 * been hit by a real execution (state stays candidate).
 * <p>Single source (R40): the stage-2 prompt bridge (ai-service) writes this
 * literal into injected candidate rows and the core save-door backfill appends
 * it to step descriptions; the ablation gate reads the literal from this very
 * file so a wording change lands once and both consumers plus the gate follow.
 * <p>Placed in common because ai-service compiles against common only — core
 * can never be a dependency of it, so the shared wording has one reachable
 * home in the module graph.
 */
public final class PrototypeHonestyMarks {

    /** Screen-facing wording (user-visible test content), not a code comment. */
    public static final String UNMEASURED_MARK = "未实测";

    private PrototypeHonestyMarks() {
    }
}
