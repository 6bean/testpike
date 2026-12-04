package com.sixbean.testpike.core.executor.domain.component;

/**
 * Wording slots used by {@link ProductionDispatchDoor} to build the on-screen
 * refusal sentence. Each dispatch family keeps its own nouns (feature name,
 * address field label, activity word, confirmation verb, fallback suggestion)
 * so the single shared message template still reads naturally per door.
 */
public record ProductionRefusalWordings(
        String featureLabel,
        String subjectLabel,
        String activityLabel,
        String confirmLabel,
        String alternativeLabel) {
}
