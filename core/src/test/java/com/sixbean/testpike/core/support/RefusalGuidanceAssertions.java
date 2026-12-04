package com.sixbean.testpike.core.support;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sixbean.testpike.common.exception.ServiceException;

/**
 * Shared R63 three-element checker for refusal-wording contract tests. One
 * implementation for every domain's refusal L2 (promotion doors, mock save
 * gate, ...): the offending value is echoed, the repair entry is quoted with
 * its on-screen label, and an action word tells the user what to do next.
 *
 * <p>Single source by design — a second copy in another test class would let
 * the contract drift apart per domain while the gate still reported green.
 */
public final class RefusalGuidanceAssertions {

    private RefusalGuidanceAssertions() {
    }

    /**
     * Fails unless the sentence contains every listed anchor (field names,
     * numeric limits or on-screen page labels the message must echo).
     */
    public static void assertContainsAll(String sentence, String... anchors) {
        for (String anchor : anchors) {
            assertTrue(sentence.contains(anchor), "missing anchor " + anchor + ": " + sentence);
        }
    }

    /**
     * Fails unless the sentence echoes every offending value, quotes at least
     * one on-screen entry label and carries an action word for the next step.
     */
    /**
     * Refusal carrying its dictionary key: the three elements live in the
     * fallback sentence, so the same checker applies.
     */
    public static void assertThreeElements(ServiceException refusal, String... echoedValues) {
        assertThreeElements(refusal.getMessage(), echoedValues);
    }

    public static void assertThreeElements(String sentence, String... echoedValues) {
        assertFalse(sentence.isBlank(), "refusal sentence must not be blank");
        for (String value : echoedValues) {
            assertTrue(sentence.contains(value),
                    "offending value not echoed: " + value + " in [" + sentence + "]");
        }
        assertTrue(sentence.contains("\u300c") || sentence.contains("\""),
                "repair entry label must be quoted: [" + sentence + "]");
        assertTrue(
                sentence.contains("\u8bf7") || sentence.contains("\u53ef\u70b9")
                        || sentence.contains("\u5efa\u8bae")
                        || sentence.contains("click") || sentence.contains("open")
                        || sentence.contains("change") || sentence.contains("submit")
                        || sentence.contains("save again") || sentence.contains("pick")
                        || sentence.contains("create") || sentence.contains("re-apply"),
                "action word missing: [" + sentence + "]");
    }
}
