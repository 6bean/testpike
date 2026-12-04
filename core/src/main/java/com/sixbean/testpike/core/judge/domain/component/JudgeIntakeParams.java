package com.sixbean.testpike.core.judge.domain.component;

/**
 * Hot-updatable intake switches for the pre-review hook.
 *
 * @param enabled whether generated cases pass the intake pre-review at all
 *                (key {@code judge.prereview.intake.enabled}, shipped on)
 * @param rubricDomain rubric family domain consulted for the published
 *                version (key {@code judge.prereview.intake.rubric-domain},
 *                shipped as {@code case})
 */
public record JudgeIntakeParams(boolean enabled, String rubricDomain) {
}
