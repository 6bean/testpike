package com.sixbean.testpike.core.judge.domain.component;

import com.sixbean.testpike.common.exception.ValidationException;
import com.sixbean.testpike.core.judge.api.dto.JudgeRuleItem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Rule-checker and pre-review refusals must carry the dictionary key and its
 * positional values so the evaluation workbench renders each sentence in the
 * reader's language. The legacy Chinese sentence stays as the readable
 * fallback; only the key transport is new.
 * <p>Plain unit run: real components constructed directly, no mocks and no
 * database, every case stops before any write.
 */
class JudgeRuleRefusalKeysTest {

    private static ValidationException refusal(Runnable action) {
        return assertThrows(ValidationException.class, action::run);
    }

    private static void assertRefusalKey(ValidationException refusal, String expectedKey,
                                         Object... expectedParams) {
        assertNotNull(refusal.refusalKey(),
                "refusal must carry a dictionary key: " + refusal.getMessage());
        assertEquals(expectedKey, refusal.refusalKey().key());
        assertArrayEquals(expectedParams, refusal.refusalKey().params());
    }

    @Test
    void lengthRangeWithoutBoundsNamesTheMissingBounds() {
        ValidationException refusal = refusal(() ->
                RuleCheckerBuiltin.lengthRange("text", null, Map.of()));
        assertRefusalKey(refusal, "judge.rule.range_required");
    }

    @Test
    void sensitiveWordsWithoutWordsNamesTheParameter() {
        ValidationException refusal = refusal(() ->
                RuleCheckerBuiltin.sensitiveWords("text", null, Map.of()));
        assertRefusalKey(refusal, "judge.rule.param_required",
                "sensitive-words", "words", "敏感词清单");
    }

    @Test
    void requiredSubstringsWithoutItemsNamesTheParameter() {
        ValidationException refusal = refusal(() ->
                RuleCheckerBuiltin.requiredSubstrings("text", null, Map.of()));
        assertRefusalKey(refusal, "judge.rule.param_required",
                "required-substrings", "items", "必需片段清单");
    }

    @Test
    void illegalActionCarriesCheckerAndValue() {
        JudgeRuleEngine engine = new JudgeRuleEngine(new RuleCheckerRegistry());
        ValidationException refusal = refusal(() -> engine.run(
                List.of(new JudgeRuleItem("length-range", Map.of("action", "abort"))),
                "text", null));
        assertRefusalKey(refusal, "judge.rule.action_invalid", "length-range", "abort");
    }

    @Test
    void capActionWithoutCapScoreNamesTheChecker() {
        JudgeRuleEngine engine = new JudgeRuleEngine(new RuleCheckerRegistry());
        ValidationException refusal = refusal(() -> engine.run(
                List.of(new JudgeRuleItem("length-range", Map.of("action", "cap"))),
                "text", null));
        assertRefusalKey(refusal, "judge.rule.cap_score_required", "length-range");
    }

    @Test
    void capActionWithOutOfRangeScoreCarriesTheValue() {
        JudgeRuleEngine engine = new JudgeRuleEngine(new RuleCheckerRegistry());
        ValidationException refusal = refusal(() -> engine.run(
                List.of(new JudgeRuleItem("length-range", Map.of("action", "cap", "capScore", 150))),
                "text", null));
        assertRefusalKey(refusal, "judge.rule.cap_score_range", "length-range", 150);
    }

    @Test
    void preReviewWithoutFinalScoreNamesTheMissingSignal() {
        JudgePreReviewGate gate = new JudgePreReviewGate();
        ValidationException refusal = refusal(() -> gate.assess(
                null, null, null, new JudgePreReviewParams(60, 20, 5)));
        assertRefusalKey(refusal, "judge.prereview.final_score_required");
    }

    @Test
    void preReviewWithOutOfRangeScoreCarriesLabelAndValue() {
        JudgePreReviewGate gate = new JudgePreReviewGate();
        ValidationException refusal = refusal(() -> gate.assess(
                null, null, 150, new JudgePreReviewParams(60, 20, 5)));
        assertRefusalKey(refusal, "judge.prereview.score_out_of_range", "合成分", 150);
    }
}
