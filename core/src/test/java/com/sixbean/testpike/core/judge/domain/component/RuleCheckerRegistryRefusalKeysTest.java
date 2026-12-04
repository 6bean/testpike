package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Refusals raised while resolving a rule checker must carry the dictionary key
 * and name the offending input so the workbench can render localized guidance.
 */
class RuleCheckerRegistryRefusalKeysTest {

    @Test
    void blankCheckerNameCarriesKey() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> new RuleCheckerRegistry().resolve("  "));

        assertEquals("judge.rule.checker_missing", refusal.refusalKey().key());
        Object[] params = refusal.refusalKey().params();
        assertEquals(1, params.length);
        assertTrue(String.valueOf(params[0]).contains("regex-required"),
                "the key params must list the available checkers: " + params[0]);
    }

    @Test
    void unknownCheckerNameCarriesKeyAndInput() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> new RuleCheckerRegistry().resolve("no-such-checker"));

        assertEquals("judge.rule.checker_unknown", refusal.refusalKey().key());
        Object[] params = refusal.refusalKey().params();
        assertEquals(2, params.length);
        assertEquals("no-such-checker", params[0]);
        assertTrue(String.valueOf(params[1]).contains("regex-required"),
                "the key params must list the available checkers: " + params[1]);
    }
}
