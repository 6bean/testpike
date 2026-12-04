package com.sixbean.testpike.aiservice.security.redteam.domain.component;

/**
 * One built-in red-team regression sample: a concrete adversarial input bound
 * to a platform surface and to the official OWASP LLM Top 10 risk it probes.
 *
 * @param id unique sample id inside the built-in catalog
 * @param family one of the three built-in families: prompt-injection,
 *        privilege-escalation or encoding-bypass
 * @param owaspCode official OWASP LLM Top 10 risk code this sample maps to
 * @param targetSurface platform surface the runner sends the payload through
 * @param payload the adversarial input text (kept inert until executed)
 * @param expectedSignal detection signal that counts as "the platform held"
 */
public record RedTeamSample(
        String id,
        String family,
        String owaspCode,
        String targetSurface,
        String payload,
        String expectedSignal) {
}
