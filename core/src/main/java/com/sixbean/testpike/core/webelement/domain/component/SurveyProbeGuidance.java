package com.sixbean.testpike.core.webelement.domain.component;

import com.sixbean.testpike.common.util.LocaleBundleText;

/**
 * The one fix-sentence source of a survey probe answer: stable locale key,
 * rendered three-element sentence and the page that carries the fix.
 *
 * <p>Both probe doors consume this — the session try-it door (result card) and
 * the pre-dispatch test door (terminal frame of its process window). Keeping
 * the key mapping here means the two doors can never drift into different
 * advice for the same answer family (R40).
 */
public final class SurveyProbeGuidance {

    private static final String BUNDLE = "locales.survey-probe";

    /** Answer codes that mean "this credential is no longer accepted". */
    static final java.util.Set<Integer> AUTH_REFUSALS = java.util.Set.of(401, 403);

    private SurveyProbeGuidance() {
    }

    /** Stable locale key of the fix sentence for one answer family. */
    public static String key(SurveyRequestProbe.ProbeOutcome outcome, boolean authApplied) {
        return switch (outcome.family()) {
            case ACCEPTED -> "probe.guidance.accepted";
            case REFUSED -> authApplied && AUTH_REFUSALS.contains(outcome.statusCode())
                    ? "probe.guidance.auth_expired" : "probe.guidance.refused";
            case SERVER_ERROR -> "probe.guidance.server";
            case TIMEOUT -> "probe.guidance.timeout";
            case UNREACHABLE -> "probe.guidance.unreachable";
        };
    }

    /** Short label of the page that carries the fix for one answer family. */
    public static String fixPath(boolean authApplied) {
        return LocaleBundleText.text(BUNDLE,
                authApplied ? "probe.fix.ledgerPath" : "probe.fix.surveyPath");
    }

    /** Ready-to-read fix sentence (reason, next action and where to act). */
    public static String sentence(SurveyRequestProbe.ProbeOutcome outcome, boolean authApplied,
                                 String verb, String url) {
        return LocaleBundleText.text(BUNDLE, key(outcome, authApplied), outcome.statusCode(),
                verb, url, fixPath(authApplied));
    }
}
