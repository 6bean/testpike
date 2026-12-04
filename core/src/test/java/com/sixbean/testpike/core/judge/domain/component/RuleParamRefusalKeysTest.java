package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Judge rule parameters refused at parse time must carry the dictionary key so
 * the workbench can render the sentence in the reader's language.
 */
class RuleParamRefusalKeysTest {

    @Test
    void nonIntegerParameterCarriesKeyAndValues() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> RuleParams.intOpt(Map.of("timeout", "abc"), "timeout"));

        assertEquals("judge.rule.param_not_integer", refusal.refusalKey().key());
        assertArrayEquals(new Object[]{"timeout", "abc"}, refusal.refusalKey().params());
    }

    @Test
    void missingRequiredPatternCarriesKeyAndValues() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> RuleParams.compile(Map.of(), "pattern", "regex-required"));

        assertEquals("judge.rule.pattern_required", refusal.refusalKey().key());
        assertArrayEquals(new Object[]{"regex-required", "pattern"}, refusal.refusalKey().params());
    }

    @Test
    void invalidPatternCarriesKeyCheckerAndExpression() {
        ValidationException refusal = assertThrows(ValidationException.class,
                () -> RuleParams.compile(Map.of("pattern", "([a-z"), "pattern", "regex-broken"));

        assertEquals("judge.rule.pattern_invalid", refusal.refusalKey().key());
        assertArrayEquals(new Object[]{"regex-broken", "([a-z"}, refusal.refusalKey().params());
    }
}
